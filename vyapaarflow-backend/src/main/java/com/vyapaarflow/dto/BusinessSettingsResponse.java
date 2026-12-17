package com.vyapaarflow.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record BusinessSettingsResponse(
        Long businessId,
        String currencyCode,
        Integer defaultCreditDays,
        String upiId,
        String paymentDisplayName,
        String paymentInstructions,
        boolean taxEnabled,
        BigDecimal defaultTaxRate,
        boolean reminderEnabled,
        boolean allowNegativeStock,
        boolean paymentQrConfigured,
        Instant paymentQrUpdatedAt
) {
    public record PaymentQrResponse(
            boolean configured,
            String upiId,
            String paymentDisplayName,
            String paymentInstructions,
            String mimeType,
            String qrDataUrl,
            Instant updatedAt
    ) {}

    public record PaymentQrMetaRequest(
            @Size(max = 120) String upiId,
            @Size(max = 120) String paymentDisplayName,
            @Size(max = 500) String paymentInstructions
    ) {}

    public record UpdateRequest(
            @NotBlank(message = "Currency code is required")
            @Size(max = 10)
            String currencyCode,

            @NotNull(message = "Default credit days is required")
            @Min(value = 0, message = "Credit days cannot be negative")
            @Max(value = 365, message = "Credit days cannot exceed 365")
            Integer defaultCreditDays,

            @Size(max = 120)
            String upiId,

            @Size(max = 120)
            String paymentDisplayName,

            @Size(max = 500)
            String paymentInstructions,

            boolean taxEnabled,

            @NotNull
            @DecimalMin("0.00")
            @DecimalMax("100.00")
            BigDecimal defaultTaxRate,

            boolean reminderEnabled,

            boolean allowNegativeStock
    ) {
    }
}
