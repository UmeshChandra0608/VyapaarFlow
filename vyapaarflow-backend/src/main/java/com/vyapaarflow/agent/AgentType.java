package com.vyapaarflow.agent;

/**
 * Controlled business automation agent types supported in VyapaarFlow (7 presentation workflows).
 */
public enum AgentType {
    OVERDUE_RECEIVABLE_DETECTOR(
            "Customer Due Reminder Agent",
            "Detects overdue customer balances, drafts personalized reminders with owner payment QR, and awaits approval.",
            true
    ),
    LOW_STOCK_MONITOR(
            "Inventory Monitoring Agent",
            "Detects products below minimum stock thresholds and prepares reorder suggestions.",
            false
    ),
    SALES_ANALYSIS(
            "Sales Analysis Agent",
            "Analyzes daily and monthly sales trends, growth, and top/slow-moving products.",
            false
    ),
    CUSTOMER_INSIGHTS(
            "Customer Insights Agent",
            "Identifies repeat buyers, purchase patterns, and customer overdue/opt-out trends.",
            false
    ),
    EXPENSE_MONITOR(
            "Expense Monitoring Agent",
            "Detects unusual month-over-month expense spikes across operating categories.",
            false
    ),
    SUPPLIER_PAYMENT(
            "Supplier Payment Agent",
            "Monitors open supplier payables and unpaid purchase invoices for payment scheduling.",
            false
    ),
    DAILY_BUSINESS_SUMMARY(
            "Business Report Agent",
            "Prepares daily, weekly, and monthly sales, profit, and collection summaries.",
            false
    );

    private final String displayName;
    private final String description;
    private final boolean sensitiveExternalAction;

    AgentType(String displayName, String description, boolean sensitiveExternalAction) {
        this.displayName = displayName;
        this.description = description;
        this.sensitiveExternalAction = sensitiveExternalAction;
    }

    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }
    public boolean isSensitiveExternalAction() { return sensitiveExternalAction; }
}
