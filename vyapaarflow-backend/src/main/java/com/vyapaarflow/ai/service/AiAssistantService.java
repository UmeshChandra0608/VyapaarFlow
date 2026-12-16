package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.*;
import com.vyapaarflow.ai.provider.AiProvider;
import com.vyapaarflow.ai.provider.DeterministicFallbackAiProvider;
import com.vyapaarflow.ai.provider.OllamaAiProvider;
import com.vyapaarflow.entity.AiInteraction;
import com.vyapaarflow.repository.AiInteractionRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Orchestrates tenant-scoped AI business intelligence on live MySQL records.
 */
@Service
public class AiAssistantService {

    private final BusinessDataContextProvider contextProvider;
    private final DeterministicFinancialCalculator calculator;
    private final AiIntentClassifier intentClassifier;
    private final OllamaAiProvider ollamaAiProvider;
    private final DeterministicFallbackAiProvider fallbackAiProvider;
    private final AiInteractionRepository interactionRepository;
    private final TenantContext tenantContext;

    public AiAssistantService(
            BusinessDataContextProvider contextProvider,
            DeterministicFinancialCalculator calculator,
            AiIntentClassifier intentClassifier,
            OllamaAiProvider ollamaAiProvider,
            DeterministicFallbackAiProvider fallbackAiProvider,
            AiInteractionRepository interactionRepository,
            TenantContext tenantContext) {
        this.contextProvider = contextProvider;
        this.calculator = calculator;
        this.intentClassifier = intentClassifier;
        this.ollamaAiProvider = ollamaAiProvider;
        this.fallbackAiProvider = fallbackAiProvider;
        this.interactionRepository = interactionRepository;
        this.tenantContext = tenantContext;
    }

    public AiProviderStatusResponse getProviderStatus() {
        OllamaAiProvider.ProbeStatus probe = ollamaAiProvider.probe();
        boolean ollamaReady = ollamaAiProvider.isAiEnabled() && probe.reachable() && probe.modelAvailable();
        String activeProvider = ollamaReady
                ? OllamaAiProvider.PROVIDER_CODE
                : DeterministicFallbackAiProvider.PROVIDER_CODE;

        String statusMessage;
        if (!ollamaAiProvider.isAiEnabled()) {
            statusMessage = "Local LLM disabled by configuration; deterministic Java business engine is active.";
        } else if (ollamaReady) {
            statusMessage = "Local Ollama connected with model " + ollamaAiProvider.getConfiguredModel() + ".";
        } else if (probe.reachable()) {
            statusMessage = "Ollama server reachable, but model " + ollamaAiProvider.getConfiguredModel()
                    + " is not pulled; using deterministic fallback.";
        } else {
            statusMessage = "Ollama is offline or unreachable; deterministic Java fallback is active.";
        }

        return new AiProviderStatusResponse(
                ollamaAiProvider.isAiEnabled(),
                activeProvider,
                probe.reachable(),
                ollamaAiProvider.getBaseUrl(),
                ollamaAiProvider.getConfiguredModel(),
                probe.modelAvailable(),
                BusinessDataContextProvider.DATA_MODE_LIVE,
                statusMessage
        );
    }

    public AiOverviewResponse getBusinessOverview() {
        BusinessContextSnapshot s = contextProvider.getAuthorizedSnapshot();
        BigDecimal netSales = calculator.calculateNetSales(s);
        BigDecimal grossProfit = calculator.calculateGrossProfit(s);
        BigDecimal netProfit = calculator.calculateNetOperatingProfit(s);
        BigDecimal margin = calculator.calculateProfitMarginPercent(s);
        BigDecimal momGrowth = calculator.calculateMomGrowthPercent(s);
        BigDecimal customerOutstanding = calculator.calculateTotalCustomerOutstanding(s);
        BigDecimal supplierOutstanding = calculator.calculateTotalSupplierOutstanding(s);

        List<String> insights = new ArrayList<>();
        if (s.totalProducts() == 0) {
            insights.add("No products added yet. Create your product catalog to track inventory valuation and stock alerts.");
        } else if (s.lowStockItems().isEmpty()) {
            insights.add("All " + s.totalProducts() + " active product(s) are currently above minimum stock thresholds.");
        } else {
            BusinessContextSnapshot.LowStockItem first = s.lowStockItems().get(0);
            insights.add(String.format("%d product(s) need restocking (e.g., %s has %s %s left vs min %s).",
                    s.lowStockItems().size(), first.name(), first.availableQty(), first.unit(), first.minStockLevel()));
        }

        if (netSales.compareTo(BigDecimal.ZERO) == 0) {
            insights.add("No sales recorded this month yet. Create an invoice in Sales & Billing to generate live revenue and COGS analytics.");
        } else if (s.previousMonthNetSales().compareTo(BigDecimal.ZERO) == 0) {
            insights.add(String.format("Current month Net Sales stand at %s %s with %s%% net margin (no prior-month sales history yet).",
                    s.currencyCode(), netSales, margin));
        } else {
            insights.add(String.format("Monthly Net Sales changed %s%% vs last month (%s %s vs %s %s) with %s%% margin.",
                    momGrowth, s.currencyCode(), netSales, s.currencyCode(), s.previousMonthNetSales(), margin));
        }

        if (customerOutstanding.compareTo(BigDecimal.ZERO) > 0) {
            insights.add(String.format("%s %s in customer receivables across %d open account(s).",
                    s.currencyCode(), customerOutstanding, s.overdueCustomers().size()));
        } else {
            insights.add("No pending customer receivables (" + s.currencyCode() + " 0.00).");
        }

        if (supplierOutstanding.compareTo(BigDecimal.ZERO) > 0) {
            insights.add(String.format("%s %s payable across %d supplier account(s).",
                    s.currencyCode(), supplierOutstanding, s.supplierDues().size()));
        }

        return new AiOverviewResponse(
                s.businessId(),
                s.businessName(),
                s.currencyCode(),
                s.dataMode(),
                s.dataNotice(),
                s.todaySales(),
                netSales,
                grossProfit,
                s.operatingExpenses(),
                netProfit,
                margin,
                momGrowth,
                customerOutstanding,
                supplierOutstanding,
                s.totalProducts(),
                s.lowStockItems().size(),
                insights,
                s.lowStockItems(),
                s.overdueCustomers(),
                s.supplierDues()
        );
    }

    @Transactional
    public AiChatResponse askQuestion(AiChatRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        String question = request.question().trim();

        BusinessContextSnapshot snapshot = contextProvider.getSnapshotForBusiness(businessId);
        AiIntentClassifier.BusinessIntent intent = intentClassifier.classify(question);
        Map<String, Object> verifiedMetrics = intentClassifier.buildScopedMetrics(intent, snapshot);
        List<String> recommendations = buildRecommendations(intent, snapshot);

        AiProvider.GenerationRequest genReq = new AiProvider.GenerationRequest(
                snapshot.businessName(),
                question,
                intent,
                snapshot.dataMode(),
                verifiedMetrics,
                recommendations
        );

        AiProvider.GenerationResult result;
        if (ollamaAiProvider.isAvailable()) {
            try {
                result = ollamaAiProvider.generate(genReq);
            } catch (Exception ex) {
                result = fallbackAiProvider.generate(genReq);
            }
        } else {
            result = fallbackAiProvider.generate(genReq);
        }

        AiInteraction saved = new AiInteraction();
        saved.setBusinessId(businessId);
        saved.setUserId(userId);
        saved.setQuestion(question);
        saved.setIntent(intent.name());
        saved.setDataMode(snapshot.dataMode());
        saved.setProviderUsed(result.providerUsed());
        saved.setAnswer(result.answer());
        saved.setRecommendedActions(String.join("\n", recommendations));
        AiInteraction persisted = interactionRepository.save(saved);

        return new AiChatResponse(
                persisted.getId(),
                persisted.getQuestion(),
                persisted.getIntent(),
                persisted.getDataMode(),
                snapshot.dataNotice(),
                result.providerUsed(),
                result.modelUsed(),
                result.llmEnhanced(),
                verifiedMetrics,
                persisted.getAnswer(),
                recommendations,
                persisted.getCreatedAt()
        );
    }

    public List<AiChatResponse> getHistory() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return interactionRepository.findTop25ByBusinessIdOrderByCreatedAtDesc(businessId)
                .stream()
                .map(entry -> new AiChatResponse(
                        entry.getId(),
                        entry.getQuestion(),
                        entry.getIntent(),
                        entry.getDataMode(),
                        BusinessDataContextProvider.LIVE_NOTICE,
                        entry.getProviderUsed(),
                        OllamaAiProvider.PROVIDER_CODE.equals(entry.getProviderUsed())
                                ? ollamaAiProvider.getConfiguredModel()
                                : DeterministicFallbackAiProvider.MODEL_CODE,
                        OllamaAiProvider.PROVIDER_CODE.equals(entry.getProviderUsed()),
                        Map.of(),
                        entry.getAnswer(),
                        entry.getRecommendedActions() == null || entry.getRecommendedActions().isBlank()
                                ? List.of()
                                : Arrays.asList(entry.getRecommendedActions().split("\n")),
                        entry.getCreatedAt()
                ))
                .toList();
    }

    private List<String> buildRecommendations(AiIntentClassifier.BusinessIntent intent, BusinessContextSnapshot s) {
        List<String> actions = new ArrayList<>();
        switch (intent) {
            case INVENTORY_AND_LOW_STOCK -> {
                if (s.totalProducts() == 0) {
                    actions.add("Add your first products and opening stock in the Products & Inventory section.");
                } else if (s.lowStockItems().isEmpty()) {
                    actions.add("All active products are well stocked above their minimum reorder levels.");
                } else {
                    s.lowStockItems().stream().limit(3).forEach(item ->
                            actions.add(String.format("Reorder %s (SKU %s): %s %s remaining, suggested reorder %s %s.",
                                    item.name(), item.sku(), item.availableQty(), item.unit(), item.suggestedReorderQty(), item.unit())));
                }
            }
            case CUSTOMER_RECEIVABLES -> {
                if (s.overdueCustomers().isEmpty()) {
                    actions.add("No customer credit balances are currently pending.");
                } else {
                    s.overdueCustomers().stream().limit(3).forEach(c ->
                            actions.add(String.format("Follow up with %s for %s %s%s.",
                                    c.customerName(), s.currencyCode(), c.outstandingAmount(),
                                    c.reminderOptOut() ? " (reminder opt-out active)" : "")));
                }
            }
            case SUPPLIER_PAYABLES -> {
                if (s.supplierDues().isEmpty()) {
                    actions.add("No pending supplier payables.");
                } else {
                    s.supplierDues().stream().limit(3).forEach(sup ->
                            actions.add(String.format("Plan payment of %s %s to %s.",
                                    s.currencyCode(), sup.outstandingAmount(), sup.supplierName())));
                }
            }
            case PROFIT_AND_EXPENSES, BUSINESS_TRENDS -> {
                BigDecimal netSales = calculator.calculateNetSales(s);
                if (netSales.compareTo(BigDecimal.ZERO) == 0) {
                    actions.add("Record purchases and sales invoices to calculate actual gross and net operating profit.");
                } else {
                    actions.add(String.format("Current net margin is %s%% on %s %s net sales.",
                            calculator.calculateProfitMarginPercent(s), s.currencyCode(), netSales));
                    if (!s.expenseBreakdown().isEmpty()) {
                        BusinessContextSnapshot.ExpenseCategoryItem topExp = s.expenseBreakdown().stream()
                                .max(java.util.Comparator.comparing(BusinessContextSnapshot.ExpenseCategoryItem::amount))
                                .orElse(null);
                        if (topExp != null) {
                            actions.add(String.format("Largest expense category this month is %s (%s %s).",
                                    topExp.category(), s.currencyCode(), topExp.amount()));
                        }
                    }
                }
            }
            case SALES_PERFORMANCE, GENERAL_OVERVIEW -> {
                if (!s.lowStockItems().isEmpty()) {
                    actions.add("Restock " + s.lowStockItems().size() + " low-stock SKU(s) to avoid stockouts.");
                }
                BigDecimal custDue = calculator.calculateTotalCustomerOutstanding(s);
                if (custDue.compareTo(BigDecimal.ZERO) > 0) {
                    actions.add("Collect " + s.currencyCode() + " " + custDue + " in open customer receivables.");
                }
                if (actions.isEmpty()) {
                    actions.add("Continue recording daily purchases, sales, and expenses to keep analytics up to date.");
                }
            }
        }
        return actions;
    }
}
