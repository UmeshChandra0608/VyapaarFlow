package com.vyapaarflow.ai.provider;

import com.vyapaarflow.ai.service.AiIntentClassifier.BusinessIntent;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * Guaranteed zero-dependency deterministic business explanation provider used when
 * Ollama is disabled, offline, or unavailable. Never invents data when zero records exist.
 */
@Component
public class DeterministicFallbackAiProvider implements AiProvider {

    public static final String PROVIDER_CODE = "DETERMINISTIC_FALLBACK";
    public static final String MODEL_CODE = "deterministic-rules-v1";

    @Override
    public String getProviderCode() {
        return PROVIDER_CODE;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public GenerationResult generate(GenerationRequest request) {
        Map<String, Object> m = request.verifiedMetrics();
        String currency = String.valueOf(m.getOrDefault("currency", "INR"));
        String prefix = "DEMO_SAMPLE".equals(request.dataMode()) ? "[Demonstration Metrics] " : "";

        String explanation = switch (request.intent()) {
            case SALES_PERFORMANCE -> {
                if (isZero(m.get("netSales")) && isZero(m.get("todaySales"))) {
                    yield String.format("%sNo sales have been recorded yet for %s this month. Create a sale invoice to start tracking revenue and product velocity.",
                            prefix, request.businessName());
                }
                yield String.format(
                        "%sFor %s, today's sales are %s %s and monthly net sales are %s %s " +
                                "(Gross %s minus Discounts %s and Returns %s). Collections stand at %s %s via UPI, " +
                                "%s %s in Cash, and %s %s on Credit.",
                        prefix, request.businessName(), currency, m.get("todaySales"),
                        currency, m.get("netSales"), m.get("monthGrossSales"),
                        m.get("monthDiscounts"), m.get("monthSalesReturns"),
                        currency, m.get("upiCollected"), currency, m.get("cashCollected"),
                        currency, m.get("creditSales")
                );
            }
            case PROFIT_AND_EXPENSES -> {
                if (isZero(m.get("netSales")) && isZero(m.get("operatingExpenses"))) {
                    yield String.format("%sNo sales or operating expenses are recorded yet for %s this month, so Net Operating Profit is %s 0.00.",
                            prefix, request.businessName(), currency);
                }
                yield String.format(
                        "%sFor %s, Net Sales are %s %s with COGS of %s %s, yielding a Gross Profit of %s %s. " +
                                "After Operating Expenses of %s %s, Net Operating Profit is %s %s (%s%% margin).",
                        prefix, request.businessName(), currency, m.get("netSales"),
                        currency, m.get("costOfGoodsSold"), currency, m.get("grossProfit"),
                        currency, m.get("operatingExpenses"), currency, m.get("netOperatingProfit"),
                        m.get("profitMarginPercent")
                );
            }
            case INVENTORY_AND_LOW_STOCK -> {
                int total = asInt(m.get("totalProducts"));
                if (total == 0) {
                    yield String.format("%sNo products are added yet for %s. Add products to track stock valuation and low-stock alerts.",
                            prefix, request.businessName());
                }
                int low = asInt(m.get("lowStockCount"));
                yield low == 0
                        ? String.format("%s%s tracks %d active product(s) valued at %s %s, and all items are above minimum stock levels.",
                        prefix, request.businessName(), total, currency, m.get("inventoryValuation"))
                        : String.format("%s%s tracks %d active product(s) valued at %s %s. %d product(s) are at or below minimum stock level and need restocking.",
                        prefix, request.businessName(), total, currency, m.get("inventoryValuation"), low);
            }
            case CUSTOMER_RECEIVABLES -> {
                if (isZero(m.get("totalCustomerOutstanding"))) {
                    yield String.format("%s%s currently has no pending customer receivables (%s 0.00).",
                            prefix, request.businessName(), currency);
                }
                yield String.format(
                        "%sTotal customer receivables for %s are %s %s across %s account(s), against a default credit term of %s days.",
                        prefix, request.businessName(), currency, m.get("totalCustomerOutstanding"),
                        m.get("overdueCustomerCount"), m.get("defaultCreditDays")
                );
            }
            case SUPPLIER_PAYABLES -> {
                if (isZero(m.get("totalSupplierOutstanding"))) {
                    yield String.format("%s%s currently owes %s 0.00 to suppliers.",
                            prefix, request.businessName(), currency);
                }
                yield String.format(
                        "%s%s currently owes %s %s across supplier payable balances.",
                        prefix, request.businessName(), currency, m.get("totalSupplierOutstanding")
                );
            }
            case BUSINESS_TRENDS -> {
                if (isZero(m.get("netSales")) && isZero(m.get("previousMonthNetSales"))) {
                    yield String.format("%sNo monthly sales history exists yet for %s to compare trends.",
                            prefix, request.businessName());
                }
                if (isZero(m.get("previousMonthNetSales"))) {
                    yield String.format("%s%s has %s %s in current month net sales. Prior-month comparison data is not yet available.",
                            prefix, request.businessName(), currency, m.get("netSales"));
                }
                yield String.format(
                        "%sMonthly Net Sales reached %s %s compared to %s %s last month (%s%% growth), " +
                                "with Net Operating Profit at %s %s (%s%% margin).",
                        prefix, currency, m.get("netSales"), currency, m.get("previousMonthNetSales"),
                        m.get("momGrowthPercent"), currency, m.get("netOperatingProfit"),
                        m.get("profitMarginPercent")
                );
            }
            case GENERAL_OVERVIEW -> {
                if (isZero(m.get("netSales")) && isZero(m.get("totalCustomerOutstanding")) && isZero(m.get("totalSupplierOutstanding"))) {
                    yield String.format("%s%s is set up with no recorded sales, receivables, or payables yet. Start by adding products, recording purchases, and creating sales.",
                            prefix, request.businessName());
                }
                yield String.format(
                        "%s%s live summary: Today's sales %s %s, Monthly Net Sales %s %s, " +
                                "Net Operating Profit %s %s (%s%% margin), Customer Receivables %s %s, " +
                                "Supplier Payables %s %s, and %s low-stock item(s).",
                        prefix, request.businessName(), currency, m.get("todaySales"),
                        currency, m.get("netSales"),
                        currency, m.get("netOperatingProfit"), m.get("profitMarginPercent"),
                        currency, m.get("totalCustomerOutstanding"),
                        currency, m.get("totalSupplierOutstanding"), m.get("lowStockCount")
                );
            }
        };

        return new GenerationResult(PROVIDER_CODE, MODEL_CODE, false, explanation);
    }

    private boolean isZero(Object val) {
        if (val == null) return true;
        if (val instanceof BigDecimal bd) return bd.compareTo(BigDecimal.ZERO) == 0;
        if (val instanceof Number n) return n.doubleValue() == 0.0;
        return false;
    }

    private int asInt(Object val) {
        if (val instanceof Number n) return n.intValue();
        if (val instanceof Collection<?> c) return c.size();
        return 0;
    }
}
