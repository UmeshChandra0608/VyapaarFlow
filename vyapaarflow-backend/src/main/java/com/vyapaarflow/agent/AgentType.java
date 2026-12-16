package com.vyapaarflow.agent;

/**
 * Controlled business automation agent types supported in VyapaarFlow.
 */
public enum AgentType {
    LOW_STOCK_MONITOR(
            "Low-Stock Monitoring Agent",
            "Detects products below minimum stock thresholds and prepares reorder suggestions.",
            false
    ),
    OVERDUE_RECEIVABLE_DETECTOR(
            "Overdue Customer Reminder Agent",
            "Identifies overdue customer balances and drafts payment reminders for owner approval.",
            true
    ),
    DAILY_BUSINESS_SUMMARY(
            "Daily Business Summary Agent",
            "Prepares daily sales, profit, and collection summary briefs for the owner.",
            false
    ),
    EXPENSE_MONITOR(
            "Expense Monitoring Agent",
            "Flags unusual month-over-month expense spikes across operating categories.",
            false
    ),
    PERFORMANCE_ALERT(
            "Business Performance Alert Agent",
            "Monitors margin compression, supplier due deadlines, and sales trends.",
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
