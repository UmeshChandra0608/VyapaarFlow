package com.vyapaarflow.security;

import com.vyapaarflow.entity.User;
import com.vyapaarflow.entity.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * Spring Security principal carrying the authenticated user's id, tenant businessId, role, and tokenVersion.
 */
public class AuthenticatedUser implements UserDetails {

    private final Long userId;
    private final Long businessId;
    private final String fullName;
    private final String email;
    private final String passwordHash;
    private final UserRole role;
    private final boolean active;
    private final int tokenVersion;

    public AuthenticatedUser(User user) {
        this.userId = user.getId();
        this.businessId = user.getBusinessId();
        this.fullName = user.getFullName();
        this.email = user.getEmail();
        this.passwordHash = user.getPasswordHash();
        this.role = user.getRole();
        this.active = user.isActive();
        this.tokenVersion = user.getTokenVersion();
    }

    public Long getUserId() { return userId; }
    public Long getBusinessId() { return businessId; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public UserRole getRole() { return role; }
    public int getTokenVersion() { return tokenVersion; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() { return passwordHash; }

    @Override
    public String getUsername() { return email; }

    @Override
    public boolean isAccountNonExpired() { return true; }

    @Override
    public boolean isAccountNonLocked() { return true; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled() { return active; }
}
