package com.vyapaarflow.dto;

public record AuthResponse(
        String token,
        String tokenType,
        UserSummary user,
        BusinessProfileResponse business
) {
    public record UserSummary(
            Long id,
            Long businessId,
            String fullName,
            String email,
            String role
    ) {
    }
}
