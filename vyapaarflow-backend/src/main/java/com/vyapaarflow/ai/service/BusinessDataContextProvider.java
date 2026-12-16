package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import com.vyapaarflow.ai.dto.BusinessContextSnapshot.*;
import com.vyapaarflow.entity.*;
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
 * Controlled, tenant-scoped context builder for AI, Analytics, and Agent services.
 * Computes all metrics directly from real MySQL records for the authenticated business_id.
 */
@Service
public class BusinessDataContextProvider {

    public static final String DATA_MODE_LIVE = "LIVE_DB";
    public static final String LIVE_NOTICE =
            "Live Business Data: Metrics below are calculated deterministically from your real VyapaarFlow database records.";

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final ProductRepository productRepository;
    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final PaymentRepository paymentRepository;
    private final ExpenseRepository expenseRepository;
    private final CustomerRepository customerRepository;
    private final SupplierRepository supplierRepository;
    private final TenantContext tenantContext;

    public BusinessDataContextProvider(
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            ProductRepository productRepository,
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            PaymentRepository paymentRepository,
            ExpenseRepository expenseRepository,
            CustomerRepository customerRepository,
            SupplierRepository supplierRepository,
            TenantContext tenantContext) {
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.productRepository = productRepository;
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.paymentRepository = paymentRepository;
        this.expenseRepository = expenseRepository;
        this.customerRepository = customerRepository;
        this.supplierRepository = supplierRepository;
        this.tenantContext = tenantContext;
    }

    public BusinessContextSnapshot getAuthorizedSnapshot() {
        return getSnapshotForBusiness(tenantContext.getCurrentBusinessId());
    }

    public BusinessContextSnapshot getSnapshotForBusiness(Long businessId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated business not found."));
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        LocalDate today = LocalDate.now(BIZ_ZONE);
        YearMonth currentMonth = YearMonth.from(today);
        YearMonth previousMonth = currentMonth.minusMonths(1);

        List<Sale> allSales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId);
        Map<Long, Sale> saleMap = new HashMap<>();
        Set<Long> currentMonthSaleIds = new HashSet<>();

        BigDecimal todaySales = BigDecimal.ZERO;
        BigDecimal monthGrossSales = BigDecimal.ZERO;
        BigDecimal monthDiscounts = BigDecimal.ZERO;
        BigDecimal previousMonthNetSales = BigDecimal.ZERO;
        BigDecimal creditSales = BigDecimal.ZERO;

        Map<Long, Integer> maxDaysOverdueByCustomer = new HashMap<>();

        for (Sale s : allSales) {
            saleMap.put(s.getId(), s);
            if (today.equals(s.getSaleDate())) {
                todaySales = todaySales.add(s.getTotalAmount());
            }
            YearMonth ym = YearMonth.from(s.getSaleDate());
            if (currentMonth.equals(ym)) {
                currentMonthSaleIds.add(s.getId());
                monthGrossSales = monthGrossSales.add(s.getSubtotal());
                monthDiscounts = monthDiscounts.add(s.getDiscountAmount());
                BigDecimal unpaid = s.getTotalAmount().subtract(s.getPaidAmount()).max(BigDecimal.ZERO);
                creditSales = creditSales.add(unpaid);
            } else if (previousMonth.equals(ym)) {
                previousMonthNetSales = previousMonthNetSales
                        .add(s.getSubtotal().subtract(s.getDiscountAmount()));
            }
            if (s.getCustomerId() != null && s.getTotalAmount().compareTo(s.getPaidAmount()) > 0
                    && s.getDueDate() != null && s.getDueDate().isBefore(today)) {
                int overdueDays = (int) ChronoUnit.DAYS.between(s.getDueDate(), today);
                maxDaysOverdueByCustomer.merge(s.getCustomerId(), overdueDays, Math::max);
            }
        }

        // Historical COGS & product performance from sale_item
        List<Product> allProducts = productRepository.findAllByBusinessIdOrderByNameAsc(businessId);
        Map<Long, Product> productMap = new HashMap<>();
        for (Product p : allProducts) {
            productMap.put(p.getId(), p);
        }

        BigDecimal cogs = BigDecimal.ZERO;
        Map<Long, BigDecimal[]> productAgg = new HashMap<>(); // [unitsSold, revenue, profit]
        for (SaleItem item : saleItemRepository.findAllByBusinessId(businessId)) {
            if (!currentMonthSaleIds.contains(item.getSaleId())) {
                continue;
            }
            cogs = cogs.add(item.getLineCogs());
            BigDecimal profit = item.getLineTotal().subtract(item.getLineCogs());
            productAgg.compute(item.getProductId(), (k, acc) -> {
                if (acc == null) {
                    return new BigDecimal[]{item.getQuantity(), item.getLineTotal(), profit};
                }
                return new BigDecimal[]{
                        acc[0].add(item.getQuantity()),
                        acc[1].add(item.getLineTotal()),
                        acc[2].add(profit)
                };
            });
        }

        List<ProductPerformanceItem> perfItems = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal[]> entry : productAgg.entrySet()) {
            Product p = productMap.get(entry.getKey());
            BigDecimal[] vals = entry.getValue();
            perfItems.add(new ProductPerformanceItem(
                    p != null ? p.getSku() : "SKU-" + entry.getKey(),
                    p != null ? p.getName() : "Product #" + entry.getKey(),
                    vals[0].setScale(2, RoundingMode.HALF_UP),
                    vals[1].setScale(2, RoundingMode.HALF_UP),
                    vals[2].setScale(2, RoundingMode.HALF_UP)
            ));
        }

        List<ProductPerformanceItem> topProducts = perfItems.stream()
                .sorted(Comparator.comparing(ProductPerformanceItem::revenue).reversed())
                .limit(5)
                .toList();

        List<ProductPerformanceItem> slowProducts = perfItems.stream()
                .sorted(Comparator.comparing(ProductPerformanceItem::unitsSold))
                .limit(5)
                .toList();

        // Collections (Cash & UPI) in current month
        BigDecimal cashCollected = BigDecimal.ZERO;
        BigDecimal upiCollected = BigDecimal.ZERO;
        for (Payment pay : paymentRepository.findAllByBusinessIdOrderByPaymentDateDescIdDesc(businessId)) {
            if ("CUSTOMER".equals(pay.getPartyType()) && currentMonth.equals(YearMonth.from(pay.getPaymentDate()))) {
                if ("CASH".equals(pay.getPaymentMethod())) {
                    cashCollected = cashCollected.add(pay.getAmount());
                } else if ("UPI".equals(pay.getPaymentMethod())) {
                    upiCollected = upiCollected.add(pay.getAmount());
                }
            }
        }

        // Inventory valuation & low stock
        int activeCount = 0;
        BigDecimal inventoryValuation = BigDecimal.ZERO;
        List<LowStockItem> lowStockItems = new ArrayList<>();
        for (Product p : allProducts) {
            if (!p.isActive()) continue;
            activeCount++;
            if (p.getCurrentStock().compareTo(BigDecimal.ZERO) > 0) {
                inventoryValuation = inventoryValuation.add(
                        p.getCurrentStock().multiply(p.getPurchasePrice()));
            }
            if (p.getCurrentStock().compareTo(p.getMinStockLevel()) <= 0) {
                BigDecimal suggested = p.getMinStockLevel().multiply(BigDecimal.valueOf(2))
                        .subtract(p.getCurrentStock())
                        .max(BigDecimal.ONE)
                        .setScale(2, RoundingMode.HALF_UP);
                lowStockItems.add(new LowStockItem(
                        p.getSku(), p.getName(), p.getCurrentStock(), p.getMinStockLevel(), p.getUnit(), suggested
                ));
            }
        }

        // Expenses in current & previous month
        BigDecimal operatingExpenses = BigDecimal.ZERO;
        Map<String, BigDecimal> curExpByCat = new LinkedHashMap<>();
        Map<String, BigDecimal> prevExpByCat = new LinkedHashMap<>();
        for (Expense e : expenseRepository.findAllByBusinessIdOrderByExpenseDateDescIdDesc(businessId)) {
            YearMonth ym = YearMonth.from(e.getExpenseDate());
            if (currentMonth.equals(ym)) {
                operatingExpenses = operatingExpenses.add(e.getAmount());
                curExpByCat.merge(e.getCategory(), e.getAmount(), BigDecimal::add);
            } else if (previousMonth.equals(ym)) {
                prevExpByCat.merge(e.getCategory(), e.getAmount(), BigDecimal::add);
            }
        }
        List<ExpenseCategoryItem> expenseBreakdown = curExpByCat.entrySet().stream()
                .map(en -> new ExpenseCategoryItem(
                        en.getKey(),
                        en.getValue().setScale(2, RoundingMode.HALF_UP),
                        prevExpByCat.getOrDefault(en.getKey(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                ))
                .toList();

        // Customer receivables & Supplier payables
        List<OverdueCustomerItem> overdueCustomers = customerRepository.findAllByBusinessIdOrderByNameAsc(businessId)
                .stream()
                .filter(c -> c.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .map(c -> new OverdueCustomerItem(
                        c.getName(),
                        c.getPhone(),
                        c.getOutstandingBalance().setScale(2, RoundingMode.HALF_UP),
                        maxDaysOverdueByCustomer.getOrDefault(c.getId(), 0),
                        c.isReminderOptOut()
                ))
                .toList();

        List<SupplierDueItem> supplierDues = supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId)
                .stream()
                .filter(s -> s.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .map(s -> new SupplierDueItem(
                        s.getName(),
                        s.getOutstandingBalance().setScale(2, RoundingMode.HALF_UP),
                        settings.getDefaultCreditDays()
                ))
                .toList();

        return new BusinessContextSnapshot(
                business.getId(),
                business.getBusinessName(),
                business.getBusinessType(),
                settings.getCurrencyCode(),
                settings.getDefaultCreditDays(),
                DATA_MODE_LIVE,
                LIVE_NOTICE,
                todaySales.setScale(2, RoundingMode.HALF_UP),
                monthGrossSales.setScale(2, RoundingMode.HALF_UP),
                monthDiscounts.setScale(2, RoundingMode.HALF_UP),
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                previousMonthNetSales.setScale(2, RoundingMode.HALF_UP),
                cashCollected.setScale(2, RoundingMode.HALF_UP),
                upiCollected.setScale(2, RoundingMode.HALF_UP),
                creditSales.setScale(2, RoundingMode.HALF_UP),
                cogs.setScale(2, RoundingMode.HALF_UP),
                operatingExpenses.setScale(2, RoundingMode.HALF_UP),
                inventoryValuation.setScale(2, RoundingMode.HALF_UP),
                activeCount,
                topProducts,
                slowProducts,
                lowStockItems,
                expenseBreakdown,
                overdueCustomers,
                supplierDues
        );
    }
}
