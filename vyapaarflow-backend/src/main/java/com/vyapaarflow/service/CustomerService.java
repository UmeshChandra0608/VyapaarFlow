package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.PartyDtos.*;
import com.vyapaarflow.dto.erp.TransactionDtos.PaymentResponse;
import com.vyapaarflow.entity.Customer;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.CustomerLedgerRepository;
import com.vyapaarflow.repository.CustomerRepository;
import com.vyapaarflow.repository.PaymentRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerLedgerRepository ledgerRepository;
    private final PaymentRepository paymentRepository;
    private final TenantContext tenantContext;

    public CustomerService(
            CustomerRepository customerRepository,
            CustomerLedgerRepository ledgerRepository,
            PaymentRepository paymentRepository,
            TenantContext tenantContext) {
        this.customerRepository = customerRepository;
        this.ledgerRepository = ledgerRepository;
        this.paymentRepository = paymentRepository;
        this.tenantContext = tenantContext;
    }

    public List<CustomerResponse> listCustomers() {
        Long businessId = tenantContext.getCurrentBusinessId();
        return customerRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .map(this::toResponse)
                .toList();
    }

    public CustomerResponse getCustomer(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Customer c = customerRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        return toResponse(c);
    }

    @Transactional
    public CustomerResponse createCustomer(CustomerRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Customer c = new Customer();
        c.setBusinessId(businessId);
        c.setName(req.name().trim());
        c.setPhone(req.phone().trim());
        c.setEmail(trimOrNull(req.email()));
        c.setAddress(trimOrNull(req.address()));
        c.setReminderOptOut(req.reminderOptOut());
        return toResponse(customerRepository.save(c));
    }

    @Transactional
    public CustomerResponse updateCustomer(Long id, CustomerRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Customer c = customerRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        c.setName(req.name().trim());
        c.setPhone(req.phone().trim());
        c.setEmail(trimOrNull(req.email()));
        c.setAddress(trimOrNull(req.address()));
        c.setReminderOptOut(req.reminderOptOut());
        return toResponse(customerRepository.save(c));
    }

    public List<LedgerEntryResponse> getLedger(Long customerId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        getCustomer(customerId);
        return ledgerRepository.findAllByBusinessIdAndCustomerIdOrderByCreatedAtDescIdDesc(businessId, customerId)
                .stream()
                .map(e -> new LedgerEntryResponse(
                        e.getId(), e.getEntryType(), e.getReferenceType(), e.getReferenceId(),
                        e.getDebitAmount(), e.getCreditAmount(), e.getBalanceAfter(),
                        e.getDescription(), e.getCreatedAt()
                ))
                .toList();
    }

    public List<PaymentResponse> getPayments(Long customerId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Customer c = customerRepository.findByIdAndBusinessId(customerId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        return paymentRepository.findAllByBusinessIdAndCustomerIdOrderByPaymentDateDescIdDesc(businessId, customerId)
                .stream()
                .map(p -> new PaymentResponse(
                        p.getId(), p.getPartyType(), customerId, c.getName(), p.getAmount(),
                        p.getPaymentMethod(), p.getReferenceNumber(), p.getPaymentDate(),
                        p.getNotes(), p.getCreatedAt()
                ))
                .toList();
    }

    public CustomerResponse toResponse(Customer c) {
        return new CustomerResponse(
                c.getId(), c.getName(), c.getPhone(), c.getEmail(), c.getAddress(),
                c.isReminderOptOut(), c.getTotalPurchases(), c.getTotalPayments(),
                c.getOutstandingBalance(), c.getLastPurchaseAt(), c.getCreatedAt()
        );
    }

    private String trimOrNull(String v) {
        if (v == null) return null;
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }
}
