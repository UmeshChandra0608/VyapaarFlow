package com.vyapaarflow.dto.erp;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public class ProductDtos {

    public record CategoryRequest(
            @NotBlank(message = "Category name is required") @Size(max = 100) String name,
            @Size(max = 255) String description
    ) {}

    public record CategoryResponse(Long id, String name, String description, Instant createdAt) {}

    public record ProductRequest(
            Long categoryId,
            @NotBlank(message = "SKU is required") @Size(max = 60) String sku,
            @Size(max = 80) String barcode,
            @NotBlank(message = "Product name is required") @Size(max = 160) String name,
            @Size(max = 500) String description,
            @NotBlank(message = "Unit is required") @Size(max = 30) String unit,
            @NotNull @DecimalMin("0.00") BigDecimal purchasePrice,
            @NotNull @DecimalMin("0.00") BigDecimal sellingPrice,
            @DecimalMin("0.000") BigDecimal openingStock,
            @NotNull @DecimalMin("0.000") BigDecimal minStockLevel
    ) {}

    public record ProductResponse(
            Long id,
            Long categoryId,
            String categoryName,
            String sku,
            String barcode,
            String name,
            String description,
            String unit,
            BigDecimal purchasePrice,
            BigDecimal sellingPrice,
            BigDecimal currentStock,
            BigDecimal minStockLevel,
            boolean lowStock,
            boolean active,
            Instant createdAt
    ) {}

    public record StockAdjustmentRequest(
            @NotNull(message = "Product is required") Long productId,
            @NotBlank(message = "Movement type is required") String movementType,
            @NotNull @DecimalMin(value = "0.001", message = "Quantity must be positive") BigDecimal quantity,
            @Size(max = 255) String notes
    ) {}

    public record StockMovementResponse(
            Long id,
            Long productId,
            String productName,
            String sku,
            String movementType,
            BigDecimal quantityChange,
            BigDecimal balanceAfter,
            BigDecimal unitCost,
            String referenceType,
            Long referenceId,
            String notes,
            Instant createdAt
    ) {}
}
