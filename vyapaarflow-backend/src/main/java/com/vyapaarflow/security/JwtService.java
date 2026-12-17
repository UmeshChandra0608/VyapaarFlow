package com.vyapaarflow.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;

/**
 * Generates and validates HMAC-SHA256 JWT tokens containing user and tenant claims.
 */
@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long expirationMs;

    public JwtService(
            @Value("${app.security.jwt.secret:}") String secret,
            @Value("${app.security.jwt.expiration-ms:86400000}") long expirationMs) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT signing secret is not configured. Set JWT_SECRET or app.security.jwt.secret in application-local.properties.");
        }
        String trimmed = secret.trim();
        if ("REPLACE_WITH_RANDOM_64_CHAR_LOCAL_JWT_SECRET".equalsIgnoreCase(trimmed)
                || "YOUR_JWT_SECRET".equalsIgnoreCase(trimmed)
                || "vyapaarflow-local-dev-jwt-secret-key-please-override-in-prod-64bytes".equals(trimmed)) {
            throw new IllegalStateException(
                    "JWT signing secret uses a disallowed placeholder or insecure default value. Configure a unique secret.");
        }
        this.signingKey = Keys.hmacShaKeyFor(normalizeSecret(trimmed));
        this.expirationMs = expirationMs;
    }

    public String generateToken(AuthenticatedUser user) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
                .subject(user.getEmail())
                .claim("uid", user.getUserId())
                .claim("bid", user.getBusinessId())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public String extractEmail(String token) {
        return parseClaims(token).getSubject();
    }

    public boolean isTokenValid(String token, AuthenticatedUser user) {
        Claims claims = parseClaims(token);
        String subject = claims.getSubject();
        Long tokenBusinessId = claims.get("bid", Long.class);
        Integer tokenVersion = claims.get("tv", Integer.class);
        int effectiveTokenVersion = tokenVersion != null ? tokenVersion : 0;
        Date expiration = claims.getExpiration();
        return subject != null
                && subject.equalsIgnoreCase(user.getEmail())
                && tokenBusinessId != null
                && tokenBusinessId.equals(user.getBusinessId())
                && effectiveTokenVersion == user.getTokenVersion()
                && expiration != null
                && expiration.after(new Date());
    }

    private byte[] normalizeSecret(String secret) {
        byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
        if (raw.length >= 32) {
            return raw;
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize JWT signing key.", ex);
        }
    }
}
