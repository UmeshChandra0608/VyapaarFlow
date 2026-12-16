package com.vyapaarflow.dto.erp;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public class PartyDtos {

    public record CustomerRequest(
            @NotBlank(message = "Customer name is required") @Size(max = 150) String name,
            @NotBlank(message = "Phone is required") @Size(max = 20) String phone,
            @Email @Size(max = 150) String email,
            @Size(max = 400) String address,
            boolean reminderOptOut
    ) {}

    public record CustomerResponse(
            Long id,
            String name,
            String phone,
            String email,
            String address,
            boolean reminderOptOut,
            BigDecimal totalPurchases,
            BigDecimal totalPayments,
            BigDecimal outstandingBalance,
            Instant lastPurchaseAt,
            Instant createdAt
    ) {}

    public record SupplierRequest(
            @NotBlank(message = "Supplier name is required") @Size(max = 150) String name,
            @NotBlank(message = "Phone is required") @Size(max = 20) String phone,
            @Email @Size(max = 150) String email,
            @Size(max = 400) String address,
            @Size(max = 30) String gstNumber
    ) {}

    public record SupplierResponse(
            Long id,
            String name,
            String phone,
            String email,
            String address,
            String gstNumber,
            BigDecimal totalPurchases,
            BigDecimal totalPaid,
            BigDecimal outstandingBalance,
            Instant createdAt
    ) {}

    public record LedgerEntryResponse(
            Long id,
            String entryType,
            String referenceType,
            Long referenceId,
            BigDecimal debitAmount,
            BigDecimal creditAmount,
            BigDecimal balanceAfter,
            String description,
            Instant createdAt
    ) {}
}
