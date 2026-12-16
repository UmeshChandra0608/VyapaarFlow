package com.vyapaarflow.ai.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Tenant-scoped business metrics snapshot assembled by controlled Java services.
 * In this sprint, transaction metrics come from a clearly-labeled demonstration
 * dataset until Sales, Inventory, and Ledger persistence modules are built.
 */
public record BusinessContextSnapshot(
        Long businessId,
        String businessName,
        String businessType,
        String currencyCode,
        Integer defaultCreditDays,
        String dataMode,
        String dataNotice,
        BigDecimal todaySales,
        BigDecimal monthGrossSales,
        BigDecimal monthDiscounts,
        BigDecimal monthSalesReturns,
        BigDecimal previousMonthNetSales,
        BigDecimal cashCollected,
        BigDecimal upiCollected,
        BigDecimal creditSales,
        BigDecimal costOfGoodsSold,
        BigDecimal operatingExpenses,
        BigDecimal inventoryValuation,
        int totalProducts,
        List<ProductPerformanceItem> topProducts,
        List<ProductPerformanceItem> slowProducts,
        List<LowStockItem> lowStockItems,
        List<ExpenseCategoryItem> expenseBreakdown,
        List<OverdueCustomerItem> overdueCustomers,
        List<SupplierDueItem> supplierDues
) {
    public record ProductPerformanceItem(String sku, String name, BigDecimal unitsSold, BigDecimal revenue, BigDecimal profit) {}
    public record LowStockItem(String sku, String name, BigDecimal availableQty, BigDecimal minStockLevel, String unit, BigDecimal suggestedReorderQty) {}
    public record ExpenseCategoryItem(String category, BigDecimal amount, BigDecimal previousMonthAmount) {}
    public record OverdueCustomerItem(String customerName, String phone, BigDecimal outstandingAmount, int daysOverdue, boolean reminderOptOut) {}
    public record SupplierDueItem(String supplierName, BigDecimal outstandingAmount, int dueInDays) {}
}
