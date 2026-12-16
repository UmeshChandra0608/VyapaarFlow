package com.vyapaarflow.ai.dto;

import java.math.BigDecimal;
import java.util.List;

public record AiOverviewResponse(
        Long businessId,
        String businessName,
        String currencyCode,
        String dataMode,
        String dataNotice,
        BigDecimal todaySales,
        BigDecimal netSales,
        BigDecimal grossProfit,
        BigDecimal operatingExpenses,
        BigDecimal netOperatingProfit,
        BigDecimal profitMarginPercent,
        BigDecimal momGrowthPercent,
        BigDecimal customerOutstanding,
        BigDecimal supplierOutstanding,
        int totalProducts,
        int lowStockCount,
        List<String> keyInsights,
        List<BusinessContextSnapshot.LowStockItem> lowStockItems,
        List<BusinessContextSnapshot.OverdueCustomerItem> overdueCustomers,
        List<BusinessContextSnapshot.SupplierDueItem> supplierDues
) {
}
