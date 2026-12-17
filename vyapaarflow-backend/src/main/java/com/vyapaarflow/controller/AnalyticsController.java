package com.vyapaarflow.controller;

import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import com.vyapaarflow.ai.service.BusinessDataContextProvider;
import com.vyapaarflow.ai.service.DeterministicFinancialCalculator;
import com.vyapaarflow.dto.AnalyticsGraphDtos.*;
import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.entity.Purchase;
import com.vyapaarflow.entity.Sale;
import com.vyapaarflow.repository.PurchaseRepository;
import com.vyapaarflow.repository.SaleRepository;
import com.vyapaarflow.security.TenantContext;
import com.vyapaarflow.service.AnalyticsGraphService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

/**
 * Provides real database-backed business dashboard KPIs and financial reports.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final BusinessDataContextProvider contextProvider;
    private final DeterministicFinancialCalculator calculator;
    private final PurchaseRepository purchaseRepository;
    private final SaleRepository saleRepository;
    private final TenantContext tenantContext;
    private final AnalyticsGraphService analyticsGraphService;

    public AnalyticsController(
            BusinessDataContextProvider contextProvider,
            DeterministicFinancialCalculator calculator,
            PurchaseRepository purchaseRepository,
            SaleRepository saleRepository,
            TenantContext tenantContext,
            AnalyticsGraphService analyticsGraphService) {
        this.contextProvider = contextProvider;
        this.calculator = calculator;
        this.purchaseRepository = purchaseRepository;
        this.saleRepository = saleRepository;
        this.tenantContext = tenantContext;
        this.analyticsGraphService = analyticsGraphService;
    }

    @GetMapping("/graphs")
    public ResponseEntity<ApiResponse<BusinessGraphsResponse>> getGraphs(
            @RequestParam(defaultValue = "30d") String range) {
        return ResponseEntity.ok(ApiResponse.ok("Business analysis graphs loaded.",
                analyticsGraphService.getBusinessGraphs(range)));
    }

    @PostMapping("/ai-chart")
    public ResponseEntity<ApiResponse<AiChartResponse>> aiChart(@Valid @RequestBody AiChartRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Business analysis chart generated.",
                analyticsGraphService.analyzeWithAiChart(request)));
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDashboard() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessContextSnapshot s = contextProvider.getSnapshotForBusiness(businessId);
        YearMonth currentMonth = YearMonth.now(BIZ_ZONE);

        List<Purchase> purchases = purchaseRepository.findAllByBusinessIdOrderByPurchaseDateDescIdDesc(businessId);
        BigDecimal monthlyPurchases = purchases.stream()
                .filter(p -> currentMonth.equals(YearMonth.from(p.getPurchaseDate())))
                .map(Purchase::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Sale> sales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId);
        Map<LocalDate, BigDecimal> dailyTrend = new LinkedHashMap<>();
        sales.stream().limit(30).forEach(sale ->
                dailyTrend.merge(sale.getSaleDate(), sale.getTotalAmount(), BigDecimal::add));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("businessName", s.businessName());
        data.put("currencyCode", s.currencyCode());
        data.put("dataMode", s.dataMode());
        data.put("todaySales", s.todaySales());
        data.put("monthlyGrossSales", s.monthGrossSales());
        data.put("monthlyDiscounts", s.monthDiscounts());
        data.put("monthlyNetSales", calculator.calculateNetSales(s));
        data.put("monthlyPurchases", monthlyPurchases);
        data.put("costOfGoodsSold", s.costOfGoodsSold());
        data.put("grossProfit", calculator.calculateGrossProfit(s));
        data.put("operatingExpenses", s.operatingExpenses());
        data.put("netOperatingProfit", calculator.calculateNetOperatingProfit(s));
        data.put("profitMarginPercent", calculator.calculateProfitMarginPercent(s));
        data.put("cashCollected", s.cashCollected());
        data.put("upiCollected", s.upiCollected());
        data.put("creditSales", s.creditSales());
        data.put("customerOutstanding", calculator.calculateTotalCustomerOutstanding(s));
        data.put("supplierOutstanding", calculator.calculateTotalSupplierOutstanding(s));
        data.put("inventoryValuation", s.inventoryValuation());
        data.put("totalProducts", s.totalProducts());
        data.put("lowStockCount", s.lowStockItems().size());
        data.put("lowStockItems", s.lowStockItems());
        data.put("topProducts", s.topProducts());
        data.put("slowProducts", s.slowProducts());
        data.put("expenseBreakdown", s.expenseBreakdown());
        data.put("dailySalesTrend", dailyTrend);
        data.put("recentSalesCount", sales.size());
        data.put("recentPurchasesCount", purchases.size());

        return ResponseEntity.ok(ApiResponse.ok("Live dashboard analytics loaded.", data));
    }
}
