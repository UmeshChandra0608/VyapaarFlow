package com.vyapaarflow.service;

import com.vyapaarflow.dto.AuthResponse;
import com.vyapaarflow.dto.BusinessProfileResponse;
import com.vyapaarflow.dto.LoginRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
import com.vyapaarflow.entity.Business;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.entity.User;
import com.vyapaarflow.entity.UserRole;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.repository.BusinessRepository;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import com.vyapaarflow.repository.UserRepository;
import com.vyapaarflow.security.AuthenticatedUser;
import com.vyapaarflow.security.JwtService;
import com.vyapaarflow.security.TenantContext;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Handles business onboarding, owner registration, login, and session profile lookup.
 */
@Service
public class AuthService {

    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final BusinessService businessService;
    private final AuditLogService auditLogService;
    private final TenantContext tenantContext;

    public AuthService(
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            BusinessService businessService,
            AuditLogService auditLogService,
            TenantContext tenantContext) {
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.businessService = businessService;
        this.auditLogService = auditLogService;
        this.tenantContext = tenantContext;
    }

    @Transactional
    public AuthResponse register(RegisterBusinessRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with this email already exists.");
        }

        Business business = new Business();
        business.setBusinessName(request.businessName().trim());
        business.setBusinessType(request.businessType().trim());
        business.setPhone(request.phone().trim());
        business.setEmail(normalizedEmail);
        business.setAddress(request.address() != null && !request.address().isBlank()
                ? request.address().trim()
                : null);
        business.setStatus("ACTIVE");
        Business savedBusiness = businessRepository.save(business);

        BusinessSettings settings = new BusinessSettings();
        settings.setBusinessId(savedBusiness.getId());
        settings.setCurrencyCode("INR");
        settings.setDefaultCreditDays(15);
        settings.setReminderEnabled(true);
        settingsRepository.save(settings);

        User owner = new User();
        owner.setBusinessId(savedBusiness.getId());
        owner.setFullName(request.ownerName().trim());
        owner.setEmail(normalizedEmail);
        owner.setPhone(request.phone().trim());
        owner.setPasswordHash(passwordEncoder.encode(request.password()));
        owner.setRole(UserRole.OWNER);
        owner.setActive(true);
        owner.setLastLoginAt(Instant.now());
        User savedOwner = userRepository.save(owner);

        auditLogService.log(
                savedBusiness.getId(),
                savedOwner.getId(),
                "BUSINESS_REGISTERED",
                "BUSINESS",
                savedBusiness.getId(),
                "Registered business " + savedBusiness.getBusinessName()
        );

        AuthenticatedUser principal = new AuthenticatedUser(savedOwner);
        String token = jwtService.generateToken(principal);
        return buildAuthResponse(token, principal, businessService.toProfileResponse(savedBusiness));
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedEmail, request.password())
        );

        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        userRepository.findByIdAndBusinessId(principal.getUserId(), principal.getBusinessId())
                .ifPresent(user -> {
                    user.setLastLoginAt(Instant.now());
                    userRepository.save(user);
                });

        auditLogService.log(
                principal.getBusinessId(),
                principal.getUserId(),
                "USER_LOGIN",
                "USER",
                principal.getUserId(),
                "User logged in"
        );

        String token = jwtService.generateToken(principal);
        BusinessProfileResponse profile = businessService.getProfileForBusiness(principal.getBusinessId());
        return buildAuthResponse(token, principal, profile);
    }

    public AuthResponse.UserSummary getCurrentUserSummary() {
        AuthenticatedUser current = tenantContext.getCurrentUser();
        return new AuthResponse.UserSummary(
                current.getUserId(),
                current.getBusinessId(),
                current.getFullName(),
                current.getEmail(),
                current.getRole().name()
        );
    }

    public void recordLogout() {
        AuthenticatedUser current = tenantContext.getCurrentUser();
        auditLogService.log(
                current.getBusinessId(),
                current.getUserId(),
                "USER_LOGOUT",
                "USER",
                current.getUserId(),
                "User logged out"
        );
    }

    private AuthResponse buildAuthResponse(String token, AuthenticatedUser principal, BusinessProfileResponse profile) {
        return new AuthResponse(
                token,
                "Bearer",
                new AuthResponse.UserSummary(
                        principal.getUserId(),
                        principal.getBusinessId(),
                        principal.getFullName(),
                        principal.getEmail(),
                        principal.getRole().name()
                ),
                profile
        );
    }
}
