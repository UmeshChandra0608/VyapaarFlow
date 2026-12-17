package com.vyapaarflow.agent;

import com.vyapaarflow.agent.dto.AgentSummaryDto;
import com.vyapaarflow.agent.dto.AgentTaskResponse;
import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import com.vyapaarflow.ai.service.BusinessDataContextProvider;
import com.vyapaarflow.ai.service.DeterministicFinancialCalculator;
import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import com.vyapaarflow.service.AuditLogService;
import com.vyapaarflow.service.ReminderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Executes controlled, tenant-isolated business automation agents on real database data
 * with duplicate prevention, pause/resume controls, and owner approval gates.
 */
@Service
public class AgentService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

    private final AgentConfigRepository configRepository;
    private final AgentTaskRepository taskRepository;
    private final BusinessDataContextProvider contextProvider;
    private final DeterministicFinancialCalculator calculator;
    private final CustomerRepository customerRepository;
    private final SaleRepository saleRepository;
    private final PurchaseRepository purchaseRepository;
    private final ReminderService reminderService;
    private final TenantContext tenantContext;
    private final AuditLogService auditLogService;

    public AgentService(
            AgentConfigRepository configRepository,
            AgentTaskRepository taskRepository,
            BusinessDataContextProvider contextProvider,
            DeterministicFinancialCalculator calculator,
            CustomerRepository customerRepository,
            SaleRepository saleRepository,
            PurchaseRepository purchaseRepository,
            ReminderService reminderService,
            TenantContext tenantContext,
            AuditLogService auditLogService) {
        this.configRepository = configRepository;
        this.taskRepository = taskRepository;
        this.contextProvider = contextProvider;
        this.calculator = calculator;
        this.customerRepository = customerRepository;
        this.saleRepository = saleRepository;
        this.purchaseRepository = purchaseRepository;
        this.reminderService = reminderService;
        this.tenantContext = tenantContext;
        this.auditLogService = auditLogService;
    }

    public List<AgentSummaryDto> listAgents() {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<String, AgentConfig> existing = new HashMap<>();
        for (AgentConfig cfg : configRepository.findAllByBusinessId(businessId)) {
            existing.put(cfg.getAgentType(), cfg);
        }

        List<AgentSummaryDto> result = new ArrayList<>();
        for (AgentType type : AgentType.values()) {
            AgentConfig cfg = existing.get(type.name());
            result.add(new AgentSummaryDto(
                    type.name(),
                    type.getDisplayName(),
                    type.getDescription(),
                    type.isSensitiveExternalAction(),
                    cfg == null || cfg.isEnabled(),
                    cfg != null ? cfg.getLastRunAt() : null
            ));
        }
        return result;
    }

    public List<AgentTaskResponse> listTasks() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return taskRepository.findTop50ByBusinessIdOrderByExecutedAtDesc(businessId)
                .stream()
                .map(task -> toResponse(task, false))
                .toList();
    }

    @Transactional
    public AgentSummaryDto setAgentEnabled(String agentTypeCode, boolean enabled) {
        AgentType type = parseAgentType(agentTypeCode);
        Long businessId = tenantContext.getCurrentBusinessId();
        AgentConfig config = configRepository.findByBusinessIdAndAgentType(businessId, type.name())
                .orElseGet(() -> createDefaultConfig(businessId, type));

        config.setEnabled(enabled);
        AgentConfig saved = configRepository.save(config);

        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                enabled ? "AGENT_RESUMED" : "AGENT_PAUSED",
                "AGENT_CONFIG",
                saved.getId(),
                type.name() + (enabled ? " resumed" : " paused")
        );

        return new AgentSummaryDto(
                type.name(),
                type.getDisplayName(),
                type.getDescription(),
                type.isSensitiveExternalAction(),
                saved.isEnabled(),
                saved.getLastRunAt()
        );
    }

    @Transactional
    public AgentTaskResponse runAgent(String agentTypeCode) {
        AgentType type = parseAgentType(agentTypeCode);
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();

        AgentConfig config = configRepository.findByBusinessIdAndAgentType(businessId, type.name())
                .orElseGet(() -> configRepository.save(createDefaultConfig(businessId, type)));

        if (!config.isEnabled()) {
            throw new ConflictException(type.getDisplayName() + " is paused. Resume it before executing.");
        }

        String dedupKey = type.name() + ":" + LocalDate.now(BUSINESS_ZONE);
        Optional<AgentTask> existingTask = taskRepository.findByBusinessIdAndDedupKey(businessId, dedupKey);
        if (existingTask.isPresent()) {
            return toResponse(existingTask.get(), true);
        }

        BusinessContextSnapshot snapshot = contextProvider.getSnapshotForBusiness(businessId);
        AgentTask task = new AgentTask();
        task.setBusinessId(businessId);
        task.setAgentType(type.name());
        task.setDedupKey(dedupKey);
        task.setDataMode(snapshot.dataMode());

        boolean generateReminders = false;
        try {
            boolean needsApproval = populateAgentAnalysis(type, snapshot, task);
            generateReminders = (type == AgentType.OVERDUE_RECEIVABLE_DETECTOR && needsApproval);
            task.setRequiresOwnerApproval(needsApproval);
            task.setStatus(needsApproval
                    ? AgentTaskStatus.PENDING_APPROVAL.name()
                    : AgentTaskStatus.COMPLETED.name());
        } catch (Exception ex) {
            task.setRequiresOwnerApproval(false);
            task.setStatus(AgentTaskStatus.FAILED.name());
            task.setRetryCount(task.getRetryCount() + 1);
            task.setTitle(type.getDisplayName() + " Failed");
            task.setSummary("Execution failed before completion.");
            task.setErrorMessage(ex.getMessage());
        }

        AgentTask saved = taskRepository.save(task);
        if (generateReminders) {
            reminderService.generateDueRemindersForTask(businessId, saved.getId());
        }
        config.setLastRunAt(Instant.now());
        configRepository.save(config);

        auditLogService.log(
                businessId,
                userId,
                "AGENT_EXECUTED",
                "AGENT_TASK",
                saved.getId(),
                "Executed " + type.name() + " -> " + saved.getStatus()
        );

        return toResponse(saved, false);
    }

    @Transactional
    public AgentTaskResponse approveTask(Long taskId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        AgentTask task = taskRepository.findByIdAndBusinessId(taskId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Agent task not found for this business."));

        if (!AgentTaskStatus.PENDING_APPROVAL.name().equals(task.getStatus())) {
            throw new ConflictException("Only PENDING_APPROVAL tasks can be approved.");
        }

        task.setStatus(AgentTaskStatus.APPROVED.name());
        task.setApprovedByUserId(userId);
        task.setApprovedAt(Instant.now());
        AgentTask saved = taskRepository.save(task);

        if (AgentType.OVERDUE_RECEIVABLE_DETECTOR.name().equals(saved.getAgentType())) {
            reminderService.syncTaskDecision(businessId, saved.getId(), "APPROVED");
        }

        auditLogService.log(
                businessId,
                userId,
                "AGENT_TASK_APPROVED",
                "AGENT_TASK",
                saved.getId(),
                "Owner approved " + saved.getAgentType()
        );

        return toResponse(saved, false);
    }

    @Transactional
    public AgentTaskResponse dismissTask(Long taskId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        AgentTask task = taskRepository.findByIdAndBusinessId(taskId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Agent task not found for this business."));

        if (!AgentTaskStatus.PENDING_APPROVAL.name().equals(task.getStatus())) {
            throw new ConflictException("Only PENDING_APPROVAL tasks can be dismissed.");
        }

        task.setStatus(AgentTaskStatus.DISMISSED.name());
        task.setApprovedByUserId(userId);
        task.setApprovedAt(Instant.now());
        AgentTask saved = taskRepository.save(task);

        if (AgentType.OVERDUE_RECEIVABLE_DETECTOR.name().equals(saved.getAgentType())) {
            reminderService.syncTaskDecision(businessId, saved.getId(), "DISMISSED");
        }

        auditLogService.log(
                businessId,
                userId,
                "AGENT_TASK_DISMISSED",
                "AGENT_TASK",
                saved.getId(),
                "Owner dismissed " + saved.getAgentType()
        );

        return toResponse(saved, false);
    }

    private boolean populateAgentAnalysis(AgentType type, BusinessContextSnapshot s, AgentTask task) {
        String c = s.currencyCode();
        Long businessId = s.businessId();
        LocalDate today = LocalDate.now(BUSINESS_ZONE);

        return switch (type) {
            case OVERDUE_RECEIVABLE_DETECTOR -> {
                BigDecimal totalDue = calculator.calculateTotalCustomerOutstanding(s);
                List<BusinessContextSnapshot.OverdueCustomerItem> eligible = s.overdueCustomers().stream()
                        .filter(cu -> !cu.reminderOptOut())
                        .toList();
                if (totalDue.compareTo(BigDecimal.ZERO) == 0 || eligible.isEmpty()) {
                    task.setTitle("No Customer Reminder Drafts Needed");
                    task.setSummary("No eligible customer accounts currently have outstanding balances.");
                    task.setRecommendedAction("No reminders drafted.");
                    yield false;
                }
                String names = eligible.stream()
                        .map(cu -> cu.customerName() + " (" + c + " " + cu.outstandingAmount()
                                + (cu.daysOverdue() > 0 ? ", " + cu.daysOverdue() + "d overdue" : "") + ")")
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("");
                task.setTitle(String.format("%d Customer Receivable(s) — %s %s Due", eligible.size(), c, totalDue));
                task.setSummary("Prepared QR-enabled reminder draft(s) for: " + names
                        + " (no external WhatsApp/SMS sent without owner approval).");
                task.setRecommendedAction("Approve to authorize reminders and share with your shop payment QR.");
                yield true;
            }
            case LOW_STOCK_MONITOR -> {
                if (s.totalProducts() == 0) {
                    task.setTitle("No Products Configured Yet");
                    task.setSummary("Add products to your catalog to enable automated low-stock detection.");
                    task.setRecommendedAction("Create products and opening stock in Products & Inventory.");
                } else if (s.lowStockItems().isEmpty()) {
                    task.setTitle("All Stock Levels Healthy");
                    task.setSummary("Checked " + s.totalProducts() + " active product(s); none are below minimum stock level.");
                    task.setRecommendedAction("No restock action required today.");
                } else {
                    task.setTitle(String.format("%d Low-Stock SKU(s) Detected", s.lowStockItems().size()));
                    String items = s.lowStockItems().stream()
                            .map(i -> String.format("%s (%s %s left, min %s, reorder %s)",
                                    i.name(), i.availableQty(), i.unit(), i.minStockLevel(), i.suggestedReorderQty()))
                            .reduce((a, b) -> a + "; " + b)
                            .orElse("");
                    task.setSummary("Low stock items: " + items);
                    task.setRecommendedAction("Create purchase orders for flagged low-stock SKUs.");
                }
                yield false;
            }
            case SALES_ANALYSIS -> {
                BigDecimal netSales = calculator.calculateNetSales(s);
                BigDecimal momGrowth = calculator.calculateMomGrowthPercent(s);
                if (netSales.compareTo(BigDecimal.ZERO) == 0) {
                    task.setTitle("No Monthly Sales Recorded Yet");
                    task.setSummary("Today's Sales: " + c + " " + s.todaySales() + " | Current Month Net Sales: " + c + " 0.00.");
                    task.setRecommendedAction("Record sales invoices in Sales & Billing to track product velocity.");
                } else {
                    String topStr = s.topProducts().isEmpty() ? "N/A"
                            : s.topProducts().get(0).name() + " (" + c + " " + s.topProducts().get(0).revenue() + ")";
                    String slowStr = s.slowProducts().isEmpty() ? "N/A"
                            : s.slowProducts().get(0).name() + " (" + s.slowProducts().get(0).unitsSold() + " units)";
                    task.setTitle(String.format("Sales Analysis — %s %s Net (%s%% MoM)", c, netSales, momGrowth));
                    task.setSummary(String.format("Today: %s %s | Top seller: %s | Slowest mover: %s | Cash %s %s, UPI %s %s, Credit %s %s.",
                            c, s.todaySales(), topStr, slowStr, c, s.cashCollected(), c, s.upiCollected(), c, s.creditSales()));
                    task.setRecommendedAction("Promote slow-moving inventory and ensure stock availability for top sellers.");
                }
                yield false;
            }
            case CUSTOMER_INSIGHTS -> {
                List<Customer> customers = customerRepository.findAllByBusinessIdOrderByNameAsc(businessId);
                List<Sale> sales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId);
                Map<Long, Integer> purchaseCounts = new HashMap<>();
                for (Sale sale : sales) {
                    if (sale.getCustomerId() != null) {
                        purchaseCounts.merge(sale.getCustomerId(), 1, Integer::sum);
                    }
                }
                long repeatBuyers = purchaseCounts.values().stream().filter(cnt -> cnt >= 2).count();
                long optOutCount = customers.stream().filter(Customer::isReminderOptOut).count();
                Customer topBuyer = customers.stream()
                        .max(Comparator.comparing(Customer::getTotalPurchases))
                        .orElse(null);
                if (customers.isEmpty()) {
                    task.setTitle("No Customer Profiles Recorded");
                    task.setSummary("Add customer accounts to track repeat purchase frequency and credit exposure.");
                    task.setRecommendedAction("Add customers in Customers & Suppliers.");
                } else {
                    task.setTitle(String.format("Customer Insights — %d Customer(s), %d Repeat Buyer(s)", customers.size(), repeatBuyers));
                    task.setSummary(String.format("Top buyer: %s (%s %s total purchases) | Open receivables: %s %s across %d account(s) | Reminder opt-outs: %d.",
                            topBuyer != null ? topBuyer.getName() : "-",
                            c, topBuyer != null ? topBuyer.getTotalPurchases() : BigDecimal.ZERO,
                            c, calculator.calculateTotalCustomerOutstanding(s),
                            s.overdueCustomers().size(), optOutCount));
                    task.setRecommendedAction("Follow up on overdue accounts and reward repeat buyers.");
                }
                yield false;
            }
            case EXPENSE_MONITOR -> {
                if (s.operatingExpenses().compareTo(BigDecimal.ZERO) == 0) {
                    task.setTitle("No Operating Expenses Recorded This Month");
                    task.setSummary("Total operating expenses this month are " + c + " 0.00.");
                    task.setRecommendedAction("Record rent, utilities, wages, and logistics in Expenses.");
                } else {
                    List<String> spikes = new ArrayList<>();
                    for (BusinessContextSnapshot.ExpenseCategoryItem e : s.expenseBreakdown()) {
                        if (e.previousMonthAmount().compareTo(BigDecimal.ZERO) > 0) {
                            BigDecimal pctChange = e.amount().subtract(e.previousMonthAmount())
                                    .multiply(BigDecimal.valueOf(100))
                                    .divide(e.previousMonthAmount(), 1, RoundingMode.HALF_UP);
                            if (pctChange.compareTo(BigDecimal.valueOf(20)) >= 0) {
                                spikes.add(e.category() + " (+" + pctChange + "% MoM)");
                            }
                        }
                    }
                    String breakdown = s.expenseBreakdown().stream()
                            .map(e -> e.category() + ": " + c + " " + e.amount() + " (prev " + c + " " + e.previousMonthAmount() + ")")
                            .reduce((a, b) -> a + "; " + b)
                            .orElse("");
                    task.setTitle(spikes.isEmpty()
                            ? String.format("Monthly Operating Expenses: %s %s", c, s.operatingExpenses())
                            : String.format("Expense Spike Alert (%d Category) — %s %s", spikes.size(), c, s.operatingExpenses()));
                    task.setSummary("Expense breakdown: " + breakdown + (spikes.isEmpty() ? "" : " | Spikes: " + String.join(", ", spikes)));
                    task.setRecommendedAction("Audit flagged categories and compare against net operating profit margin.");
                }
                yield false;
            }
            case SUPPLIER_PAYMENT -> {
                BigDecimal supplierTotal = calculator.calculateTotalSupplierOutstanding(s);
                List<Purchase> openPurchases = purchaseRepository.findAllByBusinessIdOrderByPurchaseDateDescIdDesc(businessId)
                        .stream()
                        .filter(p -> p.getTotalAmount().compareTo(p.getPaidAmount()) > 0)
                        .toList();
                if (supplierTotal.compareTo(BigDecimal.ZERO) == 0 && openPurchases.isEmpty()) {
                    task.setTitle("All Supplier Payables Cleared");
                    task.setSummary("No unpaid purchase invoices or open supplier balances pending.");
                    task.setRecommendedAction("Supplier accounts are up to date.");
                } else {
                    String topSupp = s.supplierDues().isEmpty() ? "-"
                            : s.supplierDues().get(0).supplierName() + " (" + c + " " + s.supplierDues().get(0).outstandingAmount() + ")";
                    task.setTitle(String.format("Supplier Payables: %s %s (%d Unpaid Invoice(s))", c, supplierTotal, openPurchases.size()));
                    task.setSummary(String.format("Open supplier accounts: %d | Largest balance: %s | Customer receivables available: %s %s.",
                            s.supplierDues().size(), topSupp, c, calculator.calculateTotalCustomerOutstanding(s)));
                    task.setRecommendedAction("Schedule supplier payments in Payments & Expenses to maintain credit terms.");
                }
                yield false;
            }
            case DAILY_BUSINESS_SUMMARY -> {
                LocalDate weekStart = today.minusDays(6);
                BigDecimal weeklySales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId)
                        .stream()
                        .filter(sale -> !sale.getSaleDate().isBefore(weekStart))
                        .map(Sale::getTotalAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal netSales = calculator.calculateNetSales(s);
                BigDecimal grossProfit = calculator.calculateGrossProfit(s);
                BigDecimal netProfit = calculator.calculateNetOperatingProfit(s);
                task.setTitle("Business Report (Daily / Weekly / Monthly) — " + s.businessName());
                task.setSummary(String.format(
                        "Daily Sales: %s %s | 7-Day Sales: %s %s | Month Net Sales: %s %s | Gross Profit: %s %s | Net Profit: %s %s (%s%% margin).",
                        c, s.todaySales(), c, weeklySales, c, netSales, c, grossProfit, c, netProfit,
                        calculator.calculateProfitMarginPercent(s)));
                task.setRecommendedAction(netSales.compareTo(BigDecimal.ZERO) == 0
                        ? "Record daily sales invoices to populate live profit trends."
                        : "Review daily collections, overdue reminders, and low-stock SKUs before closing.");
                yield false;
            }
        };
    }

    private AgentType parseAgentType(String code) {
        try {
            return AgentType.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new BadRequestException("Unsupported agent type: " + code);
        }
    }

    private AgentConfig createDefaultConfig(Long businessId, AgentType type) {
        AgentConfig config = new AgentConfig();
        config.setBusinessId(businessId);
        config.setAgentType(type.name());
        config.setEnabled(true);
        return config;
    }

    private AgentTaskResponse toResponse(AgentTask task, boolean duplicatePrevented) {
        return new AgentTaskResponse(
                task.getId(),
                task.getBusinessId(),
                task.getAgentType(),
                task.getDedupKey(),
                task.getStatus(),
                task.isRequiresOwnerApproval(),
                task.getTitle(),
                task.getSummary(),
                task.getRecommendedAction(),
                task.getDataMode(),
                duplicatePrevented,
                task.getRetryCount(),
                task.getErrorMessage(),
                task.getApprovedByUserId(),
                task.getApprovedAt(),
                task.getExecutedAt()
        );
    }
}
