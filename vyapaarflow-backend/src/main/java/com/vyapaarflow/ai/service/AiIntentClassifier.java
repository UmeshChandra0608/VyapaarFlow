package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Classifies natural-language business questions into controlled intents and
 * extracts only the pre-computed, tenant-authorized metrics needed for that intent.
 */
@Component
public class AiIntentClassifier {

    public enum BusinessIntent {
        SALES_PERFORMANCE,
        PROFIT_AND_EXPENSES,
        INVENTORY_AND_LOW_STOCK,
        CUSTOMER_RECEIVABLES,
        SUPPLIER_PAYABLES,
        BUSINESS_TRENDS,
        GENERAL_OVERVIEW
    }

    private final DeterministicFinancialCalculator calculator;

    public AiIntentClassifier(DeterministicFinancialCalculator calculator) {
        this.calculator = calculator;
    }

    public BusinessIntent classify(String question) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);

        if (containsAny(q, "stock", "inventory", "restock", "shortage", "reorder", "sku")) {
            return BusinessIntent.INVENTORY_AND_LOW_STOCK;
        }
        if (containsAny(q, "customer", "owe me", "receivable", "overdue", "credit", "due", "pending payment")) {
            if (containsAny(q, "supplier", "vendor", "owe supplier", "payable")) {
                return BusinessIntent.SUPPLIER_PAYABLES;
            }
            return BusinessIntent.CUSTOMER_RECEIVABLES;
        }
        if (containsAny(q, "supplier", "vendor", "payable", "owe supplier")) {
            return BusinessIntent.SUPPLIER_PAYABLES;
        }
        if (containsAny(q, "profit", "margin", "cogs", "cost of goods", "expense", "operating")) {
            return BusinessIntent.PROFIT_AND_EXPENSES;
        }
        if (containsAny(q, "trend", "compare", "last month", "growth", "forecast", "pattern")) {
            return BusinessIntent.BUSINESS_TRENDS;
        }
        if (containsAny(q, "sale", "revenue", "upi", "cash", "best", "top", "least", "slow", "selling")) {
            return BusinessIntent.SALES_PERFORMANCE;
        }
        return BusinessIntent.GENERAL_OVERVIEW;
    }

    public Map<String, Object> buildScopedMetrics(BusinessIntent intent, BusinessContextSnapshot s) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("businessName", s.businessName());
        metrics.put("businessType", s.businessType());
        metrics.put("currency", s.currencyCode());
        metrics.put("dataMode", s.dataMode());

        switch (intent) {
            case SALES_PERFORMANCE -> {
                metrics.put("todaySales", s.todaySales());
                metrics.put("monthGrossSales", s.monthGrossSales());
                metrics.put("monthDiscounts", s.monthDiscounts());
                metrics.put("monthSalesReturns", s.monthSalesReturns());
                metrics.put("netSales", calculator.calculateNetSales(s));
                metrics.put("cashCollected", s.cashCollected());
                metrics.put("upiCollected", s.upiCollected());
                metrics.put("creditSales", s.creditSales());
                metrics.put("topProducts", s.topProducts());
                metrics.put("slowProducts", s.slowProducts());
            }
            case PROFIT_AND_EXPENSES -> {
                metrics.put("netSales", calculator.calculateNetSales(s));
                metrics.put("costOfGoodsSold", s.costOfGoodsSold());
                metrics.put("grossProfit", calculator.calculateGrossProfit(s));
                metrics.put("operatingExpenses", s.operatingExpenses());
                metrics.put("netOperatingProfit", calculator.calculateNetOperatingProfit(s));
                metrics.put("profitMarginPercent", calculator.calculateProfitMarginPercent(s));
                metrics.put("expenseBreakdown", s.expenseBreakdown());
            }
            case INVENTORY_AND_LOW_STOCK -> {
                metrics.put("totalProducts", s.totalProducts());
                metrics.put("inventoryValuation", s.inventoryValuation());
                metrics.put("lowStockCount", s.lowStockItems().size());
                metrics.put("lowStockItems", s.lowStockItems());
                metrics.put("topProducts", s.topProducts());
            }
            case CUSTOMER_RECEIVABLES -> {
                metrics.put("defaultCreditDays", s.defaultCreditDays());
                metrics.put("totalCustomerOutstanding", calculator.calculateTotalCustomerOutstanding(s));
                metrics.put("overdueCustomerCount", s.overdueCustomers().size());
                metrics.put("overdueCustomers", s.overdueCustomers());
            }
            case SUPPLIER_PAYABLES -> {
                metrics.put("totalSupplierOutstanding", calculator.calculateTotalSupplierOutstanding(s));
                metrics.put("supplierDues", s.supplierDues());
            }
            case BUSINESS_TRENDS -> {
                metrics.put("netSales", calculator.calculateNetSales(s));
                metrics.put("previousMonthNetSales", s.previousMonthNetSales());
                metrics.put("momGrowthPercent", calculator.calculateMomGrowthPercent(s));
                metrics.put("netOperatingProfit", calculator.calculateNetOperatingProfit(s));
                metrics.put("profitMarginPercent", calculator.calculateProfitMarginPercent(s));
                metrics.put("expenseBreakdown", s.expenseBreakdown());
            }
            case GENERAL_OVERVIEW -> {
                metrics.put("todaySales", s.todaySales());
                metrics.put("netSales", calculator.calculateNetSales(s));
                metrics.put("grossProfit", calculator.calculateGrossProfit(s));
                metrics.put("operatingExpenses", s.operatingExpenses());
                metrics.put("netOperatingProfit", calculator.calculateNetOperatingProfit(s));
                metrics.put("profitMarginPercent", calculator.calculateProfitMarginPercent(s));
                metrics.put("momGrowthPercent", calculator.calculateMomGrowthPercent(s));
                metrics.put("totalCustomerOutstanding", calculator.calculateTotalCustomerOutstanding(s));
                metrics.put("totalSupplierOutstanding", calculator.calculateTotalSupplierOutstanding(s));
                metrics.put("lowStockCount", s.lowStockItems().size());
            }
        }
        return metrics;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
