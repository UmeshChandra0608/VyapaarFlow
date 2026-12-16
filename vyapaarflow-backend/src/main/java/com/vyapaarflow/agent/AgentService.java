package com.vyapaarflow.agent;

import com.vyapaarflow.agent.dto.AgentSummaryDto;
import com.vyapaarflow.agent.dto.AgentTaskResponse;
import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import com.vyapaarflow.ai.service.BusinessDataContextProvider;
import com.vyapaarflow.ai.service.DeterministicFinancialCalculator;
import com.vyapaarflow.entity.AgentConfig;
import com.vyapaarflow.entity.AgentTask;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.AgentConfigRepository;
import com.vyapaarflow.repository.AgentTaskRepository;
import com.vyapaarflow.security.TenantContext;
import com.vyapaarflow.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
    private final TenantContext tenantContext;
    private final AuditLogService auditLogService;

    public AgentService(
            AgentConfigRepository configRepository,
            AgentTaskRepository taskRepository,
            BusinessDataContextProvider contextProvider,
            DeterministicFinancialCalculator calculator,
            TenantContext tenantContext,
            AuditLogService auditLogService) {
        this.configRepository = configRepository;
        this.taskRepository = taskRepository;
        this.contextProvider = contextProvider;
        this.calculator = calculator;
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

        try {
            boolean needsApproval = populateAgentAnalysis(type, snapshot, task);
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
        switch (type) {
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
                            .map(i -> String.format("%s (%s %s left, min %s)", i.name(), i.availableQty(), i.unit(), i.minStockLevel()))
                            .reduce((a, b) -> a + "; " + b)
                            .orElse("");
                    task.setSummary("Low stock items: " + items);
                    task.setRecommendedAction("Create purchase orders for flagged low-stock SKUs.");
                }
                return false;
            }
            case OVERDUE_RECEIVABLE_DETECTOR -> {
                BigDecimal totalDue = calculator.calculateTotalCustomerOutstanding(s);
                List<BusinessContextSnapshot.OverdueCustomerItem> eligible = s.overdueCustomers().stream()
                        .filter(cu -> !cu.reminderOptOut())
                        .toList();
                if (totalDue.compareTo(BigDecimal.ZERO) == 0 || eligible.isEmpty()) {
                    task.setTitle("No Customer Reminder Drafts Needed");
                    task.setSummary("No eligible customer accounts currently have outstanding balances.");
                    task.setRecommendedAction("No reminders drafted.");
                    return false;
                }
                String names = eligible.stream()
                        .map(cu -> cu.customerName() + " (" + c + " " + cu.outstandingAmount() + ")")
                        .reduce((a, b) -> a + ", " + b)
                        .orElse("");
                task.setTitle(String.format("%d Customer Receivable(s) — %s %s Due", eligible.size(), c, totalDue));
                task.setSummary("Prepared reminder draft(s) for: " + names + " (no external WhatsApp/SMS sent without owner approval).");
                task.setRecommendedAction("Approve to log owner authorization for customer follow-up.");
                return true;
            }
            case DAILY_BUSINESS_SUMMARY -> {
                BigDecimal netSales = calculator.calculateNetSales(s);
                BigDecimal netProfit = calculator.calculateNetOperatingProfit(s);
                task.setTitle("Daily Business Summary — " + s.businessName());
                task.setSummary(String.format("Today's Sales: %s %s | Month Net Sales: %s %s | Net Operating Profit: %s %s (%s%% margin).",
                        c, s.todaySales(), c, netSales, c, netProfit, calculator.calculateProfitMarginPercent(s)));
                task.setRecommendedAction(netSales.compareTo(BigDecimal.ZERO) == 0
                        ? "Record daily sales invoices to populate live profit trends."
                        : "Review daily collections and low-stock SKUs before closing.");
                return false;
            }
            case EXPENSE_MONITOR -> {
                if (s.operatingExpenses().compareTo(BigDecimal.ZERO) == 0) {
                    task.setTitle("No Operating Expenses Recorded This Month");
                    task.setSummary("Total operating expenses this month are " + c + " 0.00.");
                    task.setRecommendedAction("Record rent, utilities, wages, and logistics in Expenses.");
                } else {
                    task.setTitle(String.format("Monthly Operating Expenses: %s %s", c, s.operatingExpenses()));
                    String breakdown = s.expenseBreakdown().stream()
                            .map(e -> e.category() + ": " + c + " " + e.amount())
                            .reduce((a, b) -> a + "; " + b)
                            .orElse("");
                    task.setSummary("Expense breakdown: " + breakdown);
                    task.setRecommendedAction("Compare highest expense categories against net sales margin.");
                }
                return false;
            }
            case PERFORMANCE_ALERT -> {
                BigDecimal supplierTotal = calculator.calculateTotalSupplierOutstanding(s);
                BigDecimal customerTotal = calculator.calculateTotalCustomerOutstanding(s);
                task.setTitle("Business Performance & Payable Snapshot");
                task.setSummary(String.format("Customer Receivables: %s %s | Supplier Payables: %s %s | Inventory Valuation: %s %s.",
                        c, customerTotal, c, supplierTotal, c, s.inventoryValuation()));
                task.setRecommendedAction(supplierTotal.compareTo(BigDecimal.ZERO) > 0
                        ? "Schedule supplier payments using incoming customer collections."
                        : "Financial balances are healthy.");
                return false;
            }
        }
        return false;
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
