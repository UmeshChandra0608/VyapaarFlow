package com.vyapaarflow.service;

import com.vyapaarflow.dto.PasswordResetDtos.ForgotPasswordRequest;
import com.vyapaarflow.dto.PasswordResetDtos.ForgotPasswordResponse;
import com.vyapaarflow.dto.PasswordResetDtos.ResetPasswordRequest;
import com.vyapaarflow.entity.PasswordResetToken;
import com.vyapaarflow.entity.User;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.TooManyRequestsException;
import com.vyapaarflow.repository.PasswordResetTokenRepository;
import com.vyapaarflow.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles secure, rate-limited, single-use, time-limited password reset workflows
 * storing only SHA-256 token hashes and revoking existing JWT tokens on reset.
 */
@Service
public class PasswordResetService {

    private static final int MAX_ATTEMPTS_PER_WINDOW = 5;
    private static final Duration RATE_WINDOW = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetEmailService emailService;
    private final AuditLogService auditLogService;
    private final int tokenTtlMinutes;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, Deque<Instant>> rateBuckets = new ConcurrentHashMap<>();

    public PasswordResetService(
            UserRepository userRepository,
            PasswordResetTokenRepository tokenRepository,
            PasswordEncoder passwordEncoder,
            PasswordResetEmailService emailService,
            AuditLogService auditLogService,
            @Value("${app.auth.reset-token-ttl-minutes:15}") int tokenTtlMinutes) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.tokenTtlMinutes = Math.max(5, tokenTtlMinutes);
    }

    @Transactional
    public ForgotPasswordResult requestReset(ForgotPasswordRequest request, String clientKey) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        enforceRateLimit("ip:" + (clientKey != null ? clientKey : "unknown"));
        enforceRateLimit("email:" + sha256Hex(normalizedEmail));

        boolean emailConfigured = emailService.isConfigured();
        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .filter(User::isActive);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            Instant now = Instant.now();
            tokenRepository.invalidateUnusedByUserId(user.getId(), now);

            String rawToken = generateSecureToken();
            PasswordResetToken entity = new PasswordResetToken();
            entity.setUserId(user.getId());
            entity.setTokenHash(sha256Hex(rawToken));
            entity.setExpiresAt(now.plus(Duration.ofMinutes(tokenTtlMinutes)));
            tokenRepository.save(entity);

            emailService.sendResetEmail(user.getEmail(), rawToken, tokenTtlMinutes);

            auditLogService.log(
                    user.getBusinessId(),
                    user.getId(),
                    "PASSWORD_RESET_REQUESTED",
                    "USER",
                    user.getId(),
                    "Password reset token issued (SMTP configured=" + emailConfigured + ")"
            );
        }

        String message = emailConfigured
                ? "If an account with that email exists, password reset instructions have been sent."
                : "Password reset request recorded, but SMTP email delivery is not configured in this environment so no email was sent.";

        return new ForgotPasswordResult(message, new ForgotPasswordResponse(emailConfigured, tokenTtlMinutes));
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new BadRequestException("New password and confirmation do not match.");
        }
        String rawToken = request.token().trim();
        if (rawToken.isEmpty()) {
            throw new BadRequestException("Reset token is required.");
        }

        String tokenHash = sha256Hex(rawToken);
        PasswordResetToken token = tokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BadRequestException("Invalid or expired password reset token."));

        Instant now = Instant.now();
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(now)) {
            throw new BadRequestException("Invalid or expired password reset token.");
        }

        User user = userRepository.findById(token.getUserId())
                .filter(User::isActive)
                .orElseThrow(() -> new BadRequestException("Invalid or expired password reset token."));

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);

        token.setUsedAt(now);
        tokenRepository.save(token);
        tokenRepository.invalidateUnusedByUserId(user.getId(), now);

        auditLogService.log(
                user.getBusinessId(),
                user.getId(),
                "PASSWORD_RESET_COMPLETED",
                "USER",
                user.getId(),
                "Password updated and active JWT sessions revoked"
        );
    }

    /**
     * Package-private helper for unit/integration tests so tests can exercise end-to-end
     * token verification without exposing raw tokens in API responses or logs.
     */
    String issueTokenForTest(User user, Duration ttl) {
        Instant now = Instant.now();
        tokenRepository.invalidateUnusedByUserId(user.getId(), now);
        String rawToken = generateSecureToken();
        PasswordResetToken entity = new PasswordResetToken();
        entity.setUserId(user.getId());
        entity.setTokenHash(sha256Hex(rawToken));
        entity.setExpiresAt(now.plus(ttl));
        tokenRepository.save(entity);
        return rawToken;
    }

    private void enforceRateLimit(String bucketKey) {
        Instant now = Instant.now();
        Instant cutoff = now.minus(RATE_WINDOW);
        Deque<Instant> timestamps = rateBuckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_ATTEMPTS_PER_WINDOW) {
                throw new TooManyRequestsException("Too many password reset attempts. Please try again later.");
            }
            timestamps.addLast(now);
        }
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record ForgotPasswordResult(String message, ForgotPasswordResponse data) {}
}
