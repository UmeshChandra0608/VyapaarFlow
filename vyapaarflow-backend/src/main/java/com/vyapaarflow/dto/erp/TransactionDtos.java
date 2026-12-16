package com.vyapaarflow.dto.erp;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public class TransactionDtos {

    public record PurchaseLineRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @NotNull @DecimalMin("0.00") BigDecimal unitCost
    ) {}

    public record PurchaseRequest(
            @NotNull(message = "Supplier is required") Long supplierId,
            @Size(max = 60) String invoiceNumber,
            LocalDate purchaseDate,
            @DecimalMin("0.00") BigDecimal taxAmount,
            @DecimalMin("0.00") BigDecimal paidAmount,
            String paymentMethod,
            @Size(max = 400) String notes,
            @NotEmpty(message = "At least one product is required") @Valid List<PurchaseLineRequest> items
    ) {}

    public record PurchaseItemResponse(
            Long id, Long productId, String productName, BigDecimal quantity, BigDecimal unitCost, BigDecimal lineTotal
    ) {}

    public record PurchaseResponse(
            Long id, Long supplierId, String supplierName, String invoiceNumber, LocalDate purchaseDate,
            BigDecimal subtotal, BigDecimal taxAmount, BigDecimal totalAmount, BigDecimal paidAmount,
            BigDecimal balanceDue, String paymentStatus, String notes, Instant createdAt,
            List<PurchaseItemResponse> items
    ) {}

    public record SaleLineRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @DecimalMin("0.00") BigDecimal unitPrice
    ) {}

    public record SaleRequest(
            Long customerId,
            @Size(max = 60) String invoiceNumber,
            LocalDate saleDate,
            @DecimalMin("0.00") BigDecimal discountAmount,
            @DecimalMin("0.00") BigDecimal taxAmount,
            @NotBlank(message = "Payment method is required") String paymentMethod,
            @DecimalMin("0.00") BigDecimal paidAmount,
            LocalDate dueDate,
            @Size(max = 400) String notes,
            @NotEmpty(message = "At least one product is required") @Valid List<SaleLineRequest> items
    ) {}

    public record SaleItemResponse(
            Long id, Long productId, String productName, BigDecimal quantity,
            BigDecimal unitPrice, BigDecimal costSnapshot, BigDecimal lineTotal, BigDecimal lineCogs
    ) {}

    public record SaleResponse(
            Long id, Long customerId, String customerName, String invoiceNumber, LocalDate saleDate,
            BigDecimal subtotal, BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal totalAmount,
            BigDecimal paidAmount, BigDecimal balanceDue, String paymentMethod, String paymentStatus,
            LocalDate dueDate, String notes, Instant createdAt, List<SaleItemResponse> items
    ) {}

    public record InvoiceResponse(
            String businessName, String businessAddress, String businessPhone, String gstNumber,
            String upiId, String currencyCode, SaleResponse sale
    ) {}

    public record PaymentRequest(
            @NotBlank(message = "Party type is required") String partyType,
            @NotNull(message = "Customer or Supplier ID is required") Long partyId,
            Long invoiceId,
            @Size(max = 80) String idempotencyKey,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank(message = "Payment method is required") String paymentMethod,
            @Size(max = 80) String referenceNumber,
            LocalDate paymentDate,
            @Size(max = 400) String notes
    ) {}

    public record PaymentResponse(
            Long id, String partyType, Long partyId, String partyName, BigDecimal amount,
            String paymentMethod, String referenceNumber, LocalDate paymentDate,
            String notes, Instant createdAt
    ) {}

    public record OutstandingSummaryResponse(
            BigDecimal totalCustomerReceivables,
            BigDecimal totalSupplierPayables,
            List<PartyDtos.CustomerResponse> overdueOrOpenCustomers,
            List<PartyDtos.SupplierResponse> openSuppliers
    ) {}

    public record ExpenseRequest(
            @NotBlank(message = "Expense category is required") @Size(max = 80) String category,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            LocalDate expenseDate,
            @NotBlank(message = "Payment method is required") String paymentMethod,
            @Size(max = 400) String description
    ) {}

    public record ExpenseResponse(
            Long id, String category, BigDecimal amount, LocalDate expenseDate,
            String paymentMethod, String description, Instant createdAt
    ) {}
}
