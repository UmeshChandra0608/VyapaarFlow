package com.vyapaarflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.ai.provider.DeterministicFallbackAiProvider;
import com.vyapaarflow.ai.provider.OllamaAiProvider;
import com.vyapaarflow.ai.service.BusinessDataContextProvider;
import com.vyapaarflow.dto.AnalyticsGraphDtos.*;
import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Computes tenant-scoped, BigDecimal-accurate business analysis graph datasets
 * and validates optional GenAI chart selection and narrative explanations.
 */
@Service
public class AnalyticsGraphService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");
    public static final Set<String> ALLOWED_CHART_KEYS = Set.of(
            "salesTrend",
            "revenueVsExpense",
            "productPerformance",
            "receivablesAgeing",
            "inventoryStatus",
            "supplierPayables"
    );
    public static final Set<String> ALLOWED_CHART_TYPES = Set.of(
            "LINE",
            "BAR",
            "HORIZONTAL_BAR",
            "DOUGHNUT"
    );

    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final PaymentRepository paymentRepository;
    private final ExpenseRepository expenseRepository;
    private final ProductRepository productRepository;
    private final CustomerRepository customerRepository;
    private final SupplierRepository supplierRepository;
    private final TenantContext tenantContext;
    private final OllamaAiProvider ollamaAiProvider;
    private final ObjectMapper objectMapper;

    public AnalyticsGraphService(
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            PaymentRepository paymentRepository,
            ExpenseRepository expenseRepository,
            ProductRepository productRepository,
            CustomerRepository customerRepository,
            SupplierRepository supplierRepository,
            TenantContext tenantContext,
            OllamaAiProvider ollamaAiProvider,
            ObjectMapper objectMapper) {
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.paymentRepository = paymentRepository;
        this.expenseRepository = expenseRepository;
        this.productRepository = productRepository;
        this.customerRepository = customerRepository;
        this.supplierRepository = supplierRepository;
        this.tenantContext = tenantContext;
        this.ollamaAiProvider = ollamaAiProvider;
        this.objectMapper = objectMapper;
    }

    public BusinessGraphsResponse getBusinessGraphs(String rangeParam) {
        Long businessId = tenantContext.getCurrentBusinessId();
        return getBusinessGraphsForBusiness(businessId, rangeParam);
    }

    public BusinessGraphsResponse getBusinessGraphsForBusiness(Long businessId, String rangeParam) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found."));
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        String range = normalizeRange(rangeParam);
        LocalDate today = LocalDate.now(BIZ_ZONE);
        LocalDate fromDate = resolveFromDate(range, today);
        String currency = settings.getCurrencyCode();

        List<Sale> allSales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId);
        List<Sale> rangedSales = allSales.stream()
                .filter(s -> fromDate == null || !s.getSaleDate().isBefore(fromDate))
                .toList();

        List<Payment> allPayments = paymentRepository.findAllByBusinessIdOrderByPaymentDateDescIdDesc(businessId);
        List<Payment> rangedCustomerPayments = allPayments.stream()
                .filter(p -> "CUSTOMER".equals(p.getPartyType()))
                .filter(p -> fromDate == null || !p.getPaymentDate().isBefore(fromDate))
                .toList();

        List<Expense> allExpenses = expenseRepository.findAllByBusinessIdOrderByExpenseDateDescIdDesc(businessId);
        List<Expense> rangedExpenses = allExpenses.stream()
                .filter(e -> fromDate == null || !e.getExpenseDate().isBefore(fromDate))
                .toList();

        List<Product> products = productRepository.findAllByBusinessIdOrderByNameAsc(businessId);
        List<Customer> customers = customerRepository.findAllByBusinessIdOrderByNameAsc(businessId);
        List<Supplier> suppliers = supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId);
        List<SaleItem> allSaleItems = saleItemRepository.findAllByBusinessId(businessId);

        Map<Long, Sale> rangedSaleMap = new HashMap<>();
        for (Sale s : rangedSales) {
            rangedSaleMap.put(s.getId(), s);
        }

        // Aggregate summary KPIs for range
        BigDecimal grossSales = BigDecimal.ZERO;
        BigDecimal discounts = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        for (Sale s : rangedSales) {
            grossSales = grossSales.add(s.getSubtotal());
            discounts = discounts.add(s.getDiscountAmount());
            taxTotal = taxTotal.add(s.getTaxAmount());
        }
        BigDecimal netSales = grossSales.subtract(discounts).setScale(2, RoundingMode.HALF_UP);

        Map<Long, BigDecimal> cogsBySaleId = new HashMap<>();
        BigDecimal totalCogs = BigDecimal.ZERO;
        Map<Long, BigDecimal[]> productPerf = new HashMap<>(); // [units, revenue, profit]
        for (SaleItem item : allSaleItems) {
            cogsBySaleId.merge(item.getSaleId(), item.getLineCogs(), BigDecimal::add);
            if (!rangedSaleMap.containsKey(item.getSaleId())) {
                continue;
            }
            totalCogs = totalCogs.add(item.getLineCogs());
            BigDecimal profit = item.getLineTotal().subtract(item.getLineCogs());
            productPerf.compute(item.getProductId(), (k, acc) -> acc == null
                    ? new BigDecimal[]{item.getQuantity(), item.getLineTotal(), profit}
                    : new BigDecimal[]{acc[0].add(item.getQuantity()), acc[1].add(item.getLineTotal()), acc[2].add(profit)});
        }

        BigDecimal totalExpenses = rangedExpenses.stream()
                .map(Expense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal grossProfit = netSales.subtract(totalCogs).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netProfit = grossProfit.subtract(totalExpenses).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalReceivables = customers.stream()
                .map(Customer::getOutstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalPayables = suppliers.stream()
                .map(Supplier::getOutstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> summaryKpis = new LinkedHashMap<>();
        summaryKpis.put("businessName", business.getBusinessName());
        summaryKpis.put("netSales", netSales);
        summaryKpis.put("costOfGoodsSold", totalCogs.setScale(2, RoundingMode.HALF_UP));
        summaryKpis.put("grossProfit", grossProfit);
        summaryKpis.put("operatingExpenses", totalExpenses);
        summaryKpis.put("netOperatingProfit", netProfit);
        summaryKpis.put("taxCollected", taxTotal.setScale(2, RoundingMode.HALF_UP));
        summaryKpis.put("customerOutstanding", totalReceivables);
        summaryKpis.put("supplierOutstanding", totalPayables);
        summaryKpis.put("invoiceCount", rangedSales.size());

        List<ChartDatasetResponse> charts = List.of(
                buildSalesTrendChart(range, currency, rangedSales, rangedCustomerPayments),
                buildRevenueVsExpenseChart(currency, rangedSales, cogsBySaleId, rangedExpenses),
                buildProductPerformanceChart(currency, products, productPerf),
                buildReceivablesAgeingChart(currency, today, allSales, customers),
                buildInventoryStatusChart(currency, products),
                buildSupplierPayablesChart(currency, suppliers)
        );

        return new BusinessGraphsResponse(
                range,
                rangeLabel(range),
                currency,
                BusinessDataContextProvider.DATA_MODE_LIVE,
                BusinessDataContextProvider.LIVE_NOTICE,
                summaryKpis,
                charts
        );
    }

    public AiChartResponse analyzeWithAiChart(AiChartRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        String question = request.question().trim();
        String range = normalizeRange(request.range());

        BusinessGraphsResponse graphs = getBusinessGraphsForBusiness(businessId, range);
        Map<String, ChartDatasetResponse> chartMap = new LinkedHashMap<>();
        for (ChartDatasetResponse c : graphs.charts()) {
            chartMap.put(c.chartKey(), c);
        }

        // Deterministic rule-based baseline selection & explanation
        String detKey = classifyChartKey(question);
        ChartDatasetResponse detChart = chartMap.get(detKey);
        String detType = detChart.chartType();
        List<String> detInsights = buildDeterministicInsights(detKey, detChart, graphs);
        String detExplanation = buildDeterministicExplanation(detKey, detChart, graphs);

        if (!ollamaAiProvider.isAvailable()) {
            return new AiChartResponse(
                    question, range, detKey, detType,
                    DeterministicFallbackAiProvider.PROVIDER_CODE,
                    DeterministicFallbackAiProvider.MODEL_CODE,
                    false, true,
                    "Local LLM offline; validated deterministic chart configuration active.",
                    detChart, detExplanation, detInsights
            );
        }

        try {
            String rawJson = requestOllamaChartConfig(question, range, graphs);
            AiSelection parsed = parseAndValidateAiSelection(rawJson, chartMap);
            ChartDatasetResponse selected = chartMap.get(parsed.chartKey());
            ChartDatasetResponse adapted = new ChartDatasetResponse(
                    selected.chartKey(), selected.title(), selected.subtitle(),
                    parsed.chartType(), selected.currencyCode(), selected.valueKind(),
                    selected.labels(), selected.series(), selected.emptyMessage()
            );
            return new AiChartResponse(
                    question, range, parsed.chartKey(), parsed.chartType(),
                    OllamaAiProvider.PROVIDER_CODE, ollamaAiProvider.getConfiguredModel(),
                    true, false,
                    "AI chart selection validated against allowlisted chart types and live database metrics.",
                    adapted, parsed.explanation(), parsed.insights().isEmpty() ? detInsights : parsed.insights()
            );
        } catch (Exception ex) {
            return new AiChartResponse(
                    question, range, detKey, detType,
                    DeterministicFallbackAiProvider.PROVIDER_CODE,
                    DeterministicFallbackAiProvider.MODEL_CODE,
                    false, true,
                    "AI chart configuration rejected or unavailable (" + ex.getMessage() + "); using verified fallback.",
                    detChart, detExplanation, detInsights
            );
        }
    }

    record AiSelection(String chartKey, String chartType, String explanation, List<String> insights) {}

    AiSelection parseAndValidateAiSelection(String rawText, Map<String, ChartDatasetResponse> availableCharts) {
        String cleaned = rawText.trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("AI response did not contain JSON");
        }
        cleaned = cleaned.substring(start, end + 1);
        try {
            JsonNode node = objectMapper.readTree(cleaned);
            String chartKey = node.path("chartKey").asText("").trim();
            String chartType = node.path("chartType").asText("").trim().toUpperCase(Locale.ROOT);
            String explanation = node.path("explanation").asText("").trim();

            if (!ALLOWED_CHART_KEYS.contains(chartKey) || !availableCharts.containsKey(chartKey)) {
                throw new IllegalArgumentException("Disallowed chartKey: " + chartKey);
            }
            if (!ALLOWED_CHART_TYPES.contains(chartType)) {
                throw new IllegalArgumentException("Disallowed chartType: " + chartType);
            }
            ChartDatasetResponse target = availableCharts.get(chartKey);
            if ("DOUGHNUT".equals(chartType) && target.series().size() > 1) {
                throw new IllegalArgumentException("DOUGHNUT is invalid for multi-series dataset " + chartKey);
            }
            if (explanation.isBlank()) {
                throw new IllegalArgumentException("Empty explanation");
            }
            List<String> insights = new ArrayList<>();
            if (node.path("insights").isArray()) {
                for (JsonNode item : node.path("insights")) {
                    String t = item.asText("").trim();
                    if (!t.isBlank()) insights.add(t);
                }
            }
            return new AiSelection(chartKey, chartType, explanation, insights);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed AI chart JSON", ex);
        }
    }

    private String requestOllamaChartConfig(String question, String range, BusinessGraphsResponse graphs) throws Exception {
        Map<String, Object> compactCharts = new LinkedHashMap<>();
        for (ChartDatasetResponse c : graphs.charts()) {
            compactCharts.put(c.chartKey(), Map.of(
                    "title", c.title(),
                    "labels", c.labels(),
                    "series", c.series()
            ));
        }
        String contextJson = objectMapper.writeValueAsString(Map.of(
                "range", range,
                "currency", graphs.currencyCode(),
                "summaryKpis", graphs.summaryKpis(),
                "datasets", compactCharts
        ));
        String prompt = """
                You are VyapaarFlow's controlled BI assistant. Choose the best chart for the owner's question and explain ONLY the verified numbers.
                Respond ONLY with valid JSON matching:
                {"chartKey":"one of salesTrend|revenueVsExpense|productPerformance|receivablesAgeing|inventoryStatus|supplierPayables","chartType":"one of LINE|BAR|HORIZONTAL_BAR|DOUGHNUT","explanation":"2-3 concise sentences citing only numbers from datasets/summaryKpis","insights":["bullet 1","bullet 2"]}
                Rules: Use DOUGHNUT only on single-series datasets (receivablesAgeing, supplierPayables). Never invent numbers or SQL.
                Question: %s
                Verified Data: %s
                """.formatted(question, contextJson);
        return ollamaAiProvider.generateRawPrompt(prompt, 260);
    }

    private ChartDatasetResponse buildSalesTrendChart(
            String range, String currency, List<Sale> sales, List<Payment> payments) {
        boolean monthly = "12m".equals(range) || "all".equals(range);
        Map<String, BigDecimal> salesBuckets = new TreeMap<>();
        Map<String, BigDecimal> payBuckets = new TreeMap<>();

        for (Sale s : sales) {
            String key = monthly ? YearMonth.from(s.getSaleDate()).toString() : s.getSaleDate().toString();
            salesBuckets.merge(key, s.getTotalAmount(), BigDecimal::add);
            payBuckets.putIfAbsent(key, BigDecimal.ZERO);
        }
        for (Payment p : payments) {
            String key = monthly ? YearMonth.from(p.getPaymentDate()).toString() : p.getPaymentDate().toString();
            payBuckets.merge(key, p.getAmount(), BigDecimal::add);
            salesBuckets.putIfAbsent(key, BigDecimal.ZERO);
        }

        List<String> labels = new ArrayList<>(salesBuckets.keySet());
        List<BigDecimal> salesVals = labels.stream()
                .map(k -> salesBuckets.getOrDefault(k, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)).toList();
        List<BigDecimal> payVals = labels.stream()
                .map(k -> payBuckets.getOrDefault(k, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)).toList();

        return new ChartDatasetResponse(
                "salesTrend",
                monthly ? "Monthly Sales & Collections Trend" : "Daily Sales & Collections Trend",
                "Invoiced sales vs customer payments collected (" + rangeLabel(range) + ")",
                "LINE",
                currency,
                "CURRENCY",
                labels,
                labels.isEmpty() ? List.of() : List.of(
                        new SeriesItem("Sales Invoiced", salesVals),
                        new SeriesItem("Collections", payVals)
                ),
                "No sales or customer collections recorded in this date range."
        );
    }

    private ChartDatasetResponse buildRevenueVsExpenseChart(
            String currency, List<Sale> sales, Map<Long, BigDecimal> cogsBySaleId, List<Expense> expenses) {
        Map<YearMonth, BigDecimal> netSalesByMonth = new TreeMap<>();
        Map<YearMonth, BigDecimal> cogsByMonth = new TreeMap<>();
        Map<YearMonth, BigDecimal> expByMonth = new TreeMap<>();

        for (Sale s : sales) {
            YearMonth ym = YearMonth.from(s.getSaleDate());
            netSalesByMonth.merge(ym, s.getSubtotal().subtract(s.getDiscountAmount()), BigDecimal::add);
            cogsByMonth.merge(ym, cogsBySaleId.getOrDefault(s.getId(), BigDecimal.ZERO), BigDecimal::add);
            expByMonth.putIfAbsent(ym, BigDecimal.ZERO);
        }
        for (Expense e : expenses) {
            YearMonth ym = YearMonth.from(e.getExpenseDate());
            expByMonth.merge(ym, e.getAmount(), BigDecimal::add);
            netSalesByMonth.putIfAbsent(ym, BigDecimal.ZERO);
            cogsByMonth.putIfAbsent(ym, BigDecimal.ZERO);
        }

        List<YearMonth> months = new ArrayList<>(netSalesByMonth.keySet());
        List<String> labels = months.stream().map(YearMonth::toString).toList();
        List<BigDecimal> salesVals = months.stream()
                .map(m -> netSalesByMonth.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)).toList();
        List<BigDecimal> expVals = months.stream()
                .map(m -> expByMonth.getOrDefault(m, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)).toList();
        List<BigDecimal> profitVals = months.stream()
                .map(m -> netSalesByMonth.getOrDefault(m, BigDecimal.ZERO)
                        .subtract(cogsByMonth.getOrDefault(m, BigDecimal.ZERO))
                        .subtract(expByMonth.getOrDefault(m, BigDecimal.ZERO))
                        .setScale(2, RoundingMode.HALF_UP))
                .toList();

        return new ChartDatasetResponse(
                "revenueVsExpense",
                "Revenue vs Expenses & Net Profit",
                "Monthly Net Sales, Operating Expenses, and Net Operating Profit",
                "BAR",
                currency,
                "CURRENCY",
                labels,
                labels.isEmpty() ? List.of() : List.of(
                        new SeriesItem("Net Sales", salesVals),
                        new SeriesItem("Expenses", expVals),
                        new SeriesItem("Net Profit", profitVals)
                ),
                "Record sales or expenses to populate monthly profitability bars."
        );
    }

    private ChartDatasetResponse buildProductPerformanceChart(
            String currency, List<Product> products, Map<Long, BigDecimal[]> productPerf) {
        Map<Long, Product> prodMap = new HashMap<>();
        for (Product p : products) prodMap.put(p.getId(), p);

        List<Map.Entry<Long, BigDecimal[]>> sorted = productPerf.entrySet().stream()
                .sorted((a, b) -> b.getValue()[1].compareTo(a.getValue()[1]))
                .limit(6)
                .toList();

        List<String> labels = sorted.stream()
                .map(e -> prodMap.containsKey(e.getKey()) ? prodMap.get(e.getKey()).getName() : "Product #" + e.getKey())
                .toList();
        List<BigDecimal> revenueVals = sorted.stream()
                .map(e -> e.getValue()[1].setScale(2, RoundingMode.HALF_UP)).toList();
        List<BigDecimal> profitVals = sorted.stream()
                .map(e -> e.getValue()[2].setScale(2, RoundingMode.HALF_UP)).toList();

        return new ChartDatasetResponse(
                "productPerformance",
                "Top Product Revenue & Gross Profit",
                "Calculated from historical sale_item revenue and cost snapshots",
                "BAR",
                currency,
                "CURRENCY",
                labels,
                labels.isEmpty() ? List.of() : List.of(
                        new SeriesItem("Revenue", revenueVals),
                        new SeriesItem("Gross Profit", profitVals)
                ),
                "No product sales recorded in this period."
        );
    }

    private ChartDatasetResponse buildReceivablesAgeingChart(
            String currency, LocalDate today, List<Sale> allSales, List<Customer> customers) {
        BigDecimal b0_30 = BigDecimal.ZERO;
        BigDecimal b31_60 = BigDecimal.ZERO;
        BigDecimal b61_90 = BigDecimal.ZERO;
        BigDecimal b90Plus = BigDecimal.ZERO;
        BigDecimal accountedFromInvoices = BigDecimal.ZERO;

        for (Sale s : allSales) {
            BigDecimal unpaid = s.getTotalAmount().subtract(s.getPaidAmount());
            if (unpaid.compareTo(BigDecimal.ZERO) <= 0) continue;
            accountedFromInvoices = accountedFromInvoices.add(unpaid);
            LocalDate refDate = s.getDueDate() != null ? s.getDueDate() : s.getSaleDate();
            long ageDays = Math.max(0, ChronoUnit.DAYS.between(refDate, today));
            if (ageDays <= 30) {
                b0_30 = b0_30.add(unpaid);
            } else if (ageDays <= 60) {
                b31_60 = b31_60.add(unpaid);
            } else if (ageDays <= 90) {
                b61_90 = b61_90.add(unpaid);
            } else {
                b90Plus = b90Plus.add(unpaid);
            }
        }

        BigDecimal totalOutstanding = customers.stream()
                .map(Customer::getOutstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalOutstanding.compareTo(accountedFromInvoices) > 0) {
            b0_30 = b0_30.add(totalOutstanding.subtract(accountedFromInvoices));
        }

        BigDecimal grandUnpaid = b0_30.add(b31_60).add(b61_90).add(b90Plus);
        List<String> labels = List.of("0-30 Days", "31-60 Days", "61-90 Days", "90+ Days");
        List<SeriesItem> series = grandUnpaid.compareTo(BigDecimal.ZERO) == 0
                ? List.of()
                : List.of(new SeriesItem("Receivables Due", List.of(
                        b0_30.setScale(2, RoundingMode.HALF_UP),
                        b31_60.setScale(2, RoundingMode.HALF_UP),
                        b61_90.setScale(2, RoundingMode.HALF_UP),
                        b90Plus.setScale(2, RoundingMode.HALF_UP)
                )));

        return new ChartDatasetResponse(
                "receivablesAgeing",
                "Customer Receivables Ageing",
                "Open customer dues grouped by overdue days (0-30, 31-60, 61-90, 90+)",
                "BAR",
                currency,
                "CURRENCY",
                labels,
                series,
                "No open customer receivables at present."
        );
    }

    private ChartDatasetResponse buildInventoryStatusChart(String currency, List<Product> products) {
        List<Product> active = products.stream()
                .filter(Product::isActive)
                .sorted(Comparator.comparing(p -> p.getCurrentStock().subtract(p.getMinStockLevel())))
                .limit(8)
                .toList();

        List<String> labels = active.stream().map(Product::getName).toList();
        List<BigDecimal> stockVals = active.stream()
                .map(p -> p.getCurrentStock().setScale(2, RoundingMode.HALF_UP)).toList();
        List<BigDecimal> minVals = active.stream()
                .map(p -> p.getMinStockLevel().setScale(2, RoundingMode.HALF_UP)).toList();

        return new ChartDatasetResponse(
                "inventoryStatus",
                "Inventory Stock vs Reorder Threshold",
                "Lowest-margin stock SKUs compared against configured minimum stock level",
                "HORIZONTAL_BAR",
                currency,
                "COUNT",
                labels,
                labels.isEmpty() ? List.of() : List.of(
                        new SeriesItem("Current Stock", stockVals),
                        new SeriesItem("Min Level", minVals)
                ),
                "No active products configured in inventory."
        );
    }

    private ChartDatasetResponse buildSupplierPayablesChart(String currency, List<Supplier> suppliers) {
        List<Supplier> open = suppliers.stream()
                .filter(s -> s.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .sorted(Comparator.comparing(Supplier::getOutstandingBalance).reversed())
                .limit(8)
                .toList();

        List<String> labels = open.stream().map(Supplier::getName).toList();
        List<BigDecimal> vals = open.stream()
                .map(s -> s.getOutstandingBalance().setScale(2, RoundingMode.HALF_UP)).toList();

        return new ChartDatasetResponse(
                "supplierPayables",
                "Supplier Payable Balances",
                "Outstanding vendor payables across active supplier accounts",
                "HORIZONTAL_BAR",
                currency,
                "CURRENCY",
                labels,
                labels.isEmpty() ? List.of() : List.of(new SeriesItem("Amount Payable", vals)),
                "No pending supplier payables."
        );
    }

    private String classifyChartKey(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("age") || q.contains("overdue") || q.contains("receiv") || q.contains("customer") || q.contains("udhaar")) {
            return "receivablesAgeing";
        }
        if (q.contains("supplier") || q.contains("payable") || q.contains("vendor")) {
            return "supplierPayables";
        }
        if (q.contains("stock") || q.contains("inventory") || q.contains("low")) {
            return "inventoryStatus";
        }
        if (q.contains("product") || q.contains("top") || q.contains("slow") || q.contains("best") || q.contains("sku")) {
            return "productPerformance";
        }
        if (q.contains("expense") || q.contains("profit") || q.contains("margin") || q.contains("cost")) {
            return "revenueVsExpense";
        }
        return "salesTrend";
    }

    private String buildDeterministicExplanation(
            String chartKey, ChartDatasetResponse chart, BusinessGraphsResponse graphs) {
        String cur = graphs.currencyCode();
        Map<String, Object> kpis = graphs.summaryKpis();
        if (chart.series().isEmpty()) {
            return chart.emptyMessage() + " (Verified from live " + graphs.rangeLabel() + " records.)";
        }
        return switch (chartKey) {
            case "receivablesAgeing" -> String.format(
                    "Total open customer receivables stand at %s %s across ageing buckets (%s). Prioritize older overdue buckets first to accelerate working capital.",
                    cur, kpis.get("customerOutstanding"), formatFirstSeriesSummary(chart, cur));
            case "revenueVsExpense" -> String.format(
                    "For %s, Net Sales are %s %s against COGS of %s %s and Operating Expenses of %s %s, yielding Net Operating Profit of %s %s.",
                    graphs.rangeLabel(), cur, kpis.get("netSales"), cur, kpis.get("costOfGoodsSold"),
                    cur, kpis.get("operatingExpenses"), cur, kpis.get("netOperatingProfit"));
            case "productPerformance" -> String.format(
                    "Showing top-performing products by invoiced revenue and historical gross profit (%s). Top item: %s.",
                    graphs.rangeLabel(), chart.labels().get(0) + " (" + cur + " " + chart.series().get(0).values().get(0) + ")");
            case "inventoryStatus" -> String.format(
                    "Comparing live stock quantities against minimum stock levels for active SKUs. Lowest stock item: %s (%s units vs min %s).",
                    chart.labels().get(0), chart.series().get(0).values().get(0), chart.series().get(1).values().get(0));
            case "supplierPayables" -> String.format(
                    "Total supplier payables are %s %s. Highest payable account: %s (%s %s).",
                    cur, kpis.get("supplierOutstanding"), chart.labels().get(0), cur, chart.series().get(0).values().get(0));
            default -> String.format(
                    "Across %s invoices in %s, Net Sales total %s %s and Net Operating Profit is %s %s.",
                    kpis.get("invoiceCount"), graphs.rangeLabel(), cur, kpis.get("netSales"), cur, kpis.get("netOperatingProfit"));
        };
    }

    private List<String> buildDeterministicInsights(
            String chartKey, ChartDatasetResponse chart, BusinessGraphsResponse graphs) {
        String cur = graphs.currencyCode();
        List<String> insights = new ArrayList<>();
        if (chart.series().isEmpty()) {
            insights.add(chart.emptyMessage());
            return insights;
        }
        insights.add("Chart type: " + chart.chartType() + " backed by live MySQL BigDecimal aggregates.");
        if (!chart.labels().isEmpty() && !chart.series().isEmpty() && !chart.series().get(0).values().isEmpty()) {
            String unitPrefix = "CURRENCY".equals(chart.valueKind()) ? cur + " " : "";
            insights.add("Primary series (" + chart.series().get(0).name() + ") starts at "
                    + chart.labels().get(0) + ": " + unitPrefix + chart.series().get(0).values().get(0) + ".");
        }
        return insights;
    }

    private String formatFirstSeriesSummary(ChartDatasetResponse chart, String cur) {
        if (chart.labels().isEmpty() || chart.series().isEmpty()) return "-";
        List<BigDecimal> vals = chart.series().get(0).values();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(chart.labels().size(), vals.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(chart.labels().get(i)).append(": ").append(cur).append(" ").append(vals.get(i));
        }
        return sb.toString();
    }

    private String normalizeRange(String rangeParam) {
        if (rangeParam == null || rangeParam.isBlank()) return "30d";
        String r = rangeParam.trim().toLowerCase(Locale.ROOT);
        if (!Set.of("30d", "90d", "12m", "all").contains(r)) {
            throw new BadRequestException("Range must be one of: 30d, 90d, 12m, all.");
        }
        return r;
    }

    private LocalDate resolveFromDate(String range, LocalDate today) {
        return switch (range) {
            case "30d" -> today.minusDays(29);
            case "90d" -> today.minusDays(89);
            case "12m" -> today.minusMonths(11).withDayOfMonth(1);
            default -> null;
        };
    }

    private String rangeLabel(String range) {
        return switch (range) {
            case "30d" -> "Last 30 Days";
            case "90d" -> "Last 90 Days";
            case "12m" -> "Last 12 Months";
            default -> "All Time";
        };
    }
}
