package com.vyapaarflow.security;

import com.vyapaarflow.entity.User;
import com.vyapaarflow.entity.UserRole;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    @Test
    void constructorRejectsBlankAndDisallowedPlaceholderSecrets() {
        assertThrows(IllegalStateException.class, () -> new JwtService("", 86400000L));
        assertThrows(IllegalStateException.class, () -> new JwtService("   ", 86400000L));
        assertThrows(IllegalStateException.class, () -> new JwtService("YOUR_JWT_SECRET", 86400000L));
        assertThrows(IllegalStateException.class,
                () -> new JwtService("REPLACE_WITH_RANDOM_64_CHAR_LOCAL_JWT_SECRET", 86400000L));
        assertThrows(IllegalStateException.class,
                () -> new JwtService("vyapaarflow-local-dev-jwt-secret-key-please-override-in-prod-64bytes", 86400000L));
    }

    @Test
    void generatesAndValidatesTokenWithExplicitSecret() {
        String runtimeSecret = UUID.randomUUID() + "-" + UUID.randomUUID();
        JwtService jwtService = new JwtService(runtimeSecret, 86400000L);

        User user = new User();
        user.setBusinessId(10L);
        user.setFullName("Test Owner");
        user.setEmail("owner@example.com");
        user.setPasswordHash("unused");
        user.setRole(UserRole.OWNER);
        user.setActive(true);

        AuthenticatedUser principal = new AuthenticatedUser(user);
        String token = jwtService.generateToken(principal);

        assertNotNull(token);
        assertEquals("owner@example.com", jwtService.extractEmail(token));
    }
}
