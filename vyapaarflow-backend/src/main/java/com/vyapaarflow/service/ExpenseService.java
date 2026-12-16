package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.TransactionDtos.ExpenseRequest;
import com.vyapaarflow.dto.erp.TransactionDtos.ExpenseResponse;
import com.vyapaarflow.entity.Expense;
import com.vyapaarflow.repository.ExpenseRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

@Service
public class ExpenseService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final ExpenseRepository expenseRepository;
    private final TenantContext tenantContext;

    public ExpenseService(ExpenseRepository expenseRepository, TenantContext tenantContext) {
        this.expenseRepository = expenseRepository;
        this.tenantContext = tenantContext;
    }

    public List<ExpenseResponse> listExpenses() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return expenseRepository.findAllByBusinessIdOrderByExpenseDateDescIdDesc(businessId).stream()
                .map(e -> new ExpenseResponse(
                        e.getId(), e.getCategory(), e.getAmount(), e.getExpenseDate(),
                        e.getPaymentMethod(), e.getDescription(), e.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public ExpenseResponse createExpense(ExpenseRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Expense e = new Expense();
        e.setBusinessId(businessId);
        e.setCategory(req.category().trim());
        e.setAmount(req.amount());
        e.setExpenseDate(req.expenseDate() != null ? req.expenseDate() : LocalDate.now(BIZ_ZONE));
        e.setPaymentMethod(req.paymentMethod().trim().toUpperCase(Locale.ROOT));
        e.setDescription(req.description() != null ? req.description().trim() : null);
        e.setCreatedByUserId(tenantContext.getCurrentUserId());

        Expense saved = expenseRepository.save(e);
        return new ExpenseResponse(
                saved.getId(), saved.getCategory(), saved.getAmount(), saved.getExpenseDate(),
                saved.getPaymentMethod(), saved.getDescription(), saved.getCreatedAt()
        );
    }
}
