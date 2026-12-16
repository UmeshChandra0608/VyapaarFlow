package com.vyapaarflow.security;

import com.vyapaarflow.entity.UserRole;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the current authenticated user and tenant (business_id) strictly
 * from the Spring SecurityContext populated by verified JWT credentials.
 */
@Component
public class TenantContext {

    public AuthenticatedUser getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new AccessDeniedException("Authentication is required.");
        }
        return user;
    }

    public Long getCurrentBusinessId() {
        return getCurrentUser().getBusinessId();
    }

    public Long getCurrentUserId() {
        return getCurrentUser().getUserId();
    }

    public UserRole getCurrentRole() {
        return getCurrentUser().getRole();
    }
}
