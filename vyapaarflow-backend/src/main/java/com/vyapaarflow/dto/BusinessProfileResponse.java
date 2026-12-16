package com.vyapaarflow.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record BusinessProfileResponse(
        Long id,
        String businessName,
        String businessType,
        String phone,
        String email,
        String address,
        String gstNumber,
        String status,
        Instant createdAt
) {
    public record UpdateRequest(
            @NotBlank(message = "Business name is required")
            @Size(max = 150)
            String businessName,

            @NotBlank(message = "Business type is required")
            @Size(max = 60)
            String businessType,

            @NotBlank(message = "Phone number is required")
            @Size(max = 20)
            String phone,

            @Email(message = "Provide a valid email address")
            @Size(max = 150)
            String email,

            @Size(max = 500)
            String address,

            @Size(max = 30)
            String gstNumber
    ) {
    }
}
