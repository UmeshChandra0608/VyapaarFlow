package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.AuthResponse;
import com.vyapaarflow.dto.LoginRequest;
import com.vyapaarflow.dto.PasswordResetDtos.ForgotPasswordRequest;
import com.vyapaarflow.dto.PasswordResetDtos.ForgotPasswordResponse;
import com.vyapaarflow.dto.PasswordResetDtos.ResetPasswordRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
import com.vyapaarflow.service.AuthService;
import com.vyapaarflow.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Exposes business registration, login, logout, password reset, and current-session endpoints.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterBusinessRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Business registered successfully.", response));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(ApiResponse.ok("Login successful.", response));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AuthResponse.UserSummary>> me() {
        return ResponseEntity.ok(ApiResponse.ok("Authenticated user loaded.", authService.getCurrentUserSummary()));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout() {
        authService.recordLogout();
        return ResponseEntity.ok(ApiResponse.ok("Logged out successfully.", null));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<ForgotPasswordResponse>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest) {
        String clientIp = httpRequest.getRemoteAddr();
        PasswordResetService.ForgotPasswordResult result = passwordResetService.requestReset(request, clientIp);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result.data()));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully. Please sign in with your new password.", null));
    }
}
