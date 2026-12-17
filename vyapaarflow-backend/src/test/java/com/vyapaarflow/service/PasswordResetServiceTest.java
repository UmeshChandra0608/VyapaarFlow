package com.vyapaarflow.service;

import com.vyapaarflow.dto.PasswordResetDtos.ForgotPasswordRequest;
import com.vyapaarflow.dto.PasswordResetDtos.ResetPasswordRequest;
import com.vyapaarflow.entity.PasswordResetToken;
import com.vyapaarflow.entity.User;
import com.vyapaarflow.entity.UserRole;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.TooManyRequestsException;
import com.vyapaarflow.repository.PasswordResetTokenRepository;
import com.vyapaarflow.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordResetTokenRepository tokenRepository;
    @Mock private PasswordResetEmailService emailService;
    @Mock private AuditLogService auditLogService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(
                userRepository, tokenRepository, passwordEncoder, emailService, auditLogService, 15);
    }

    @Test
    void requestResetDoesNotDiscloseExistenceAndRateLimitsAbuse() {
        when(emailService.isConfigured()).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("unknown@example.com")).thenReturn(Optional.empty());

        User active = user(1L, "owner@example.com");
        when(userRepository.findByEmailIgnoreCase("owner@example.com")).thenReturn(Optional.of(active));

        var r1 = service.requestReset(new ForgotPasswordRequest("unknown@example.com"), "10.0.0.1");
        var r2 = service.requestReset(new ForgotPasswordRequest("owner@example.com"), "10.0.0.2");

        assertEquals(r1.message(), r2.message());
        assertFalse(r2.data().emailDeliveryConfigured());

        ArgumentCaptor<PasswordResetToken> cap = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(cap.capture());
        assertEquals(64, cap.getValue().getTokenHash().length());

        for (int i = 0; i < 4; i++) {
            service.requestReset(new ForgotPasswordRequest("unknown" + i + "@example.com"), "10.0.0.99");
        }
        service.requestReset(new ForgotPasswordRequest("unknown4@example.com"), "10.0.0.99");
        assertThrows(TooManyRequestsException.class, () ->
                service.requestReset(new ForgotPasswordRequest("unknown5@example.com"), "10.0.0.99"));
    }

    @Test
    void resetPasswordEnforcesMatchExpirySingleUseAndRevokesTokenVersion() {
        User user = user(5L, "shop@example.com");
        String rawToken = "secure-raw-token-value";
        String hash = PasswordResetService.sha256Hex(rawToken);

        PasswordResetToken validToken = new PasswordResetToken();
        validToken.setUserId(5L);
        validToken.setTokenHash(hash);
        validToken.setExpiresAt(Instant.now().plusSeconds(300));

        assertThrows(BadRequestException.class, () ->
                service.resetPassword(new ResetPasswordRequest(rawToken, "NewPass#123", "Different#123")));

        when(tokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(validToken));
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));

        service.resetPassword(new ResetPasswordRequest(rawToken, "NewPass#123", "NewPass#123"));

        assertTrue(passwordEncoder.matches("NewPass#123", user.getPasswordHash()));
        assertEquals(1, user.getTokenVersion());
        assertNotNull(validToken.getUsedAt());

        // Reuse must fail
        assertThrows(BadRequestException.class, () ->
                service.resetPassword(new ResetPasswordRequest(rawToken, "OtherPass#123", "OtherPass#123")));

        // Expired token must fail
        PasswordResetToken expired = new PasswordResetToken();
        expired.setUserId(5L);
        expired.setTokenHash(PasswordResetService.sha256Hex("expired-token"));
        expired.setExpiresAt(Instant.now().minusSeconds(10));
        when(tokenRepository.findByTokenHash(expired.getTokenHash())).thenReturn(Optional.of(expired));
        assertThrows(BadRequestException.class, () ->
                service.resetPassword(new ResetPasswordRequest("expired-token", "NewPass#123", "NewPass#123")));
    }

    private User user(Long id, String email) {
        User u = new User();
        u.setId(id);
        u.setBusinessId(10L);
        u.setFullName("Owner");
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("OldPass#123"));
        u.setRole(UserRole.OWNER);
        u.setActive(true);
        return u;
    }
}
