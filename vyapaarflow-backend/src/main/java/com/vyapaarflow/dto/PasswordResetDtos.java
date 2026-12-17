package com.vyapaarflow.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class PasswordResetDtos {

    public record ForgotPasswordRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Enter a valid email address")
            @Size(max = 150)
            String email
    ) {}

    public record ForgotPasswordResponse(
            boolean emailDeliveryConfigured,
            int tokenTtlMinutes
    ) {}

    public record ResetPasswordRequest(
            @NotBlank(message = "Reset token is required")
            @Size(max = 200)
            String token,

            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
            String newPassword,

            @NotBlank(message = "Password confirmation is required")
            String confirmPassword
    ) {}
}
