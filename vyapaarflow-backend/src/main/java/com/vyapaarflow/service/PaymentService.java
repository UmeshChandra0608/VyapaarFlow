package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.PartyDtos.CustomerResponse;
import com.vyapaarflow.dto.erp.PartyDtos.SupplierResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.*;
import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class PaymentService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final CustomerRepository customerRepository;
    private final SupplierRepository supplierRepository;
    private final SaleRepository saleRepository;
    private final PurchaseRepository purchaseRepository;
    private final CustomerLedgerRepository customerLedgerRepository;
    private final SupplierLedgerRepository supplierLedgerRepository;
    private final CustomerService customerService;
    private final SupplierService supplierService;
    private final TenantContext tenantContext;

    public PaymentService(
            PaymentRepository paymentRepository,
            PaymentAllocationRepository allocationRepository,
            CustomerRepository customerRepository,
            SupplierRepository supplierRepository,
            SaleRepository saleRepository,
            PurchaseRepository purchaseRepository,
            CustomerLedgerRepository customerLedgerRepository,
            SupplierLedgerRepository supplierLedgerRepository,
            CustomerService customerService,
            SupplierService supplierService,
            TenantContext tenantContext) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.customerRepository = customerRepository;
        this.supplierRepository = supplierRepository;
        this.saleRepository = saleRepository;
        this.purchaseRepository = purchaseRepository;
        this.customerLedgerRepository = customerLedgerRepository;
        this.supplierLedgerRepository = supplierLedgerRepository;
        this.customerService = customerService;
        this.supplierService = supplierService;
        this.tenantContext = tenantContext;
    }

    public List<PaymentResponse> listPayments() {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<Long, String> custMap = new HashMap<>();
        for (Customer c : customerRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            custMap.put(c.getId(), c.getName());
        }
        Map<Long, String> suppMap = new HashMap<>();
        for (Supplier s : supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            suppMap.put(s.getId(), s.getName());
        }
        return paymentRepository.findAllByBusinessIdOrderByPaymentDateDescIdDesc(businessId).stream()
                .map(p -> {
                    Long partyId = "CUSTOMER".equals(p.getPartyType()) ? p.getCustomerId() : p.getSupplierId();
                    String partyName = "CUSTOMER".equals(p.getPartyType())
                            ? (partyId != null ? custMap.getOrDefault(partyId, "Customer") : "Walk-in Customer")
                            : suppMap.getOrDefault(partyId, "Supplier");
                    return new PaymentResponse(
                            p.getId(), p.getPartyType(), partyId, partyName, p.getAmount(),
                            p.getPaymentMethod(), p.getReferenceNumber(), p.getPaymentDate(),
                            p.getNotes(), p.getCreatedAt()
                    );
                })
                .toList();
    }

    public OutstandingSummaryResponse getOutstandingSummary() {
        Long businessId = tenantContext.getCurrentBusinessId();
        List<CustomerResponse> customers = customerRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .filter(c -> c.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .map(customerService::toResponse)
                .toList();
        List<SupplierResponse> suppliers = supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId).stream()
                .filter(s -> s.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .map(supplierService::toResponse)
                .toList();

        BigDecimal totalRec = customers.stream()
                .map(CustomerResponse::outstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalPay = suppliers.stream()
                .map(SupplierResponse::outstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new OutstandingSummaryResponse(totalRec, totalPay, customers, suppliers);
    }

    @Transactional
    public PaymentResponse recordPayment(PaymentRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();

        String idemKey = req.idempotencyKey() != null && !req.idempotencyKey().isBlank()
                ? req.idempotencyKey().trim() : null;
        if (idemKey != null && paymentRepository.existsByBusinessIdAndIdempotencyKey(businessId, idemKey)) {
            throw new ConflictException("Duplicate payment request detected (idempotency key already processed).");
        }

        String partyType = req.partyType().trim().toUpperCase(Locale.ROOT);
        String method = req.paymentMethod().trim().toUpperCase(Locale.ROOT);
        LocalDate date = req.paymentDate() != null ? req.paymentDate() : LocalDate.now(BIZ_ZONE);
        BigDecimal amount = req.amount().setScale(2, RoundingMode.HALF_UP);

        if ("CUSTOMER".equals(partyType)) {
            return recordCustomerReceipt(businessId, userId, req, idemKey, method, date, amount);
        } else if ("SUPPLIER".equals(partyType)) {
            return recordSupplierPayment(businessId, userId, req, idemKey, method, date, amount);
        } else {
            throw new BadRequestException("Party type must be CUSTOMER or SUPPLIER.");
        }
    }

    private PaymentResponse recordCustomerReceipt(
            Long businessId, Long userId, PaymentRequest req,
            String idemKey, String method, LocalDate date, BigDecimal amount) {
        Customer customer = customerRepository.findByIdAndBusinessId(req.partyId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));

        if (amount.compareTo(customer.getOutstandingBalance()) > 0) {
            throw new BadRequestException("Payment exceeds customer's outstanding balance (" + customer.getOutstandingBalance() + ").");
        }

        Payment payment = new Payment();
        payment.setBusinessId(businessId);
        payment.setPartyType("CUSTOMER");
        payment.setCustomerId(customer.getId());
        payment.setIdempotencyKey(idemKey);
        payment.setAmount(amount);
        payment.setPaymentMethod(method);
        payment.setReferenceNumber(req.referenceNumber() != null ? req.referenceNumber().trim() : null);
        payment.setPaymentDate(date);
        payment.setNotes(req.notes() != null ? req.notes().trim() : null);
        payment.setCreatedByUserId(userId);
        Payment saved = paymentRepository.save(payment);

        BigDecimal remainingToAllocate = amount;
        if (req.invoiceId() != null) {
            Sale target = saleRepository.findByIdAndBusinessId(req.invoiceId(), businessId)
                    .orElseThrow(() -> new ResourceNotFoundException("Target sale invoice not found."));
            if (!Objects.equals(target.getCustomerId(), customer.getId())) {
                throw new BadRequestException("Selected invoice does not belong to this customer.");
            }
            BigDecimal due = target.getTotalAmount().subtract(target.getPaidAmount());
            if (remainingToAllocate.compareTo(due) > 0) {
                throw new BadRequestException("Payment exceeds invoice due amount (" + due + ").");
            }
            allocateToSale(businessId, saved.getId(), target, remainingToAllocate);
        } else {
            List<Sale> openSales = saleRepository.findAllByBusinessIdAndCustomerIdOrderBySaleDateAscIdAsc(businessId, customer.getId());
            for (Sale s : openSales) {
                if (remainingToAllocate.compareTo(BigDecimal.ZERO) <= 0) break;
                BigDecimal due = s.getTotalAmount().subtract(s.getPaidAmount());
                if (due.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal alloc = remainingToAllocate.min(due);
                    allocateToSale(businessId, saved.getId(), s, alloc);
                    remainingToAllocate = remainingToAllocate.subtract(alloc);
                }
            }
        }

        BigDecimal newBalance = customer.getOutstandingBalance().subtract(amount);
        customer.setTotalPayments(customer.getTotalPayments().add(amount));
        customer.setOutstandingBalance(newBalance);
        customerRepository.save(customer);

        CustomerLedger entry = new CustomerLedger();
        entry.setBusinessId(businessId);
        entry.setCustomerId(customer.getId());
        entry.setEntryType("CREDIT_PAYMENT");
        entry.setReferenceType("PAYMENT");
        entry.setReferenceId(saved.getId());
        entry.setDebitAmount(BigDecimal.ZERO);
        entry.setCreditAmount(amount);
        entry.setBalanceAfter(newBalance);
        entry.setDescription("Customer receipt (" + method + ")"
                + (req.referenceNumber() != null && !req.referenceNumber().isBlank() ? " Ref: " + req.referenceNumber().trim() : ""));
        customerLedgerRepository.save(entry);

        return new PaymentResponse(
                saved.getId(), "CUSTOMER", customer.getId(), customer.getName(),
                saved.getAmount(), saved.getPaymentMethod(), saved.getReferenceNumber(),
                saved.getPaymentDate(), saved.getNotes(), saved.getCreatedAt()
        );
    }

    private PaymentResponse recordSupplierPayment(
            Long businessId, Long userId, PaymentRequest req,
            String idemKey, String method, LocalDate date, BigDecimal amount) {
        Supplier supplier = supplierRepository.findByIdAndBusinessId(req.partyId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        if (amount.compareTo(supplier.getOutstandingBalance()) > 0) {
            throw new BadRequestException("Payment exceeds supplier's outstanding payable (" + supplier.getOutstandingBalance() + ").");
        }

        Payment payment = new Payment();
        payment.setBusinessId(businessId);
        payment.setPartyType("SUPPLIER");
        payment.setSupplierId(supplier.getId());
        payment.setIdempotencyKey(idemKey);
        payment.setAmount(amount);
        payment.setPaymentMethod(method);
        payment.setReferenceNumber(req.referenceNumber() != null ? req.referenceNumber().trim() : null);
        payment.setPaymentDate(date);
        payment.setNotes(req.notes() != null ? req.notes().trim() : null);
        payment.setCreatedByUserId(userId);
        Payment saved = paymentRepository.save(payment);

        BigDecimal remaining = amount;
        if (req.invoiceId() != null) {
            Purchase target = purchaseRepository.findByIdAndBusinessId(req.invoiceId(), businessId)
                    .orElseThrow(() -> new ResourceNotFoundException("Target purchase not found."));
            if (!Objects.equals(target.getSupplierId(), supplier.getId())) {
                throw new BadRequestException("Selected purchase does not belong to this supplier.");
            }
            BigDecimal due = target.getTotalAmount().subtract(target.getPaidAmount());
            if (remaining.compareTo(due) > 0) {
                throw new BadRequestException("Payment exceeds purchase balance due (" + due + ").");
            }
            allocateToPurchase(businessId, saved.getId(), target, remaining);
        } else {
            List<Purchase> openPurchases = purchaseRepository.findAllByBusinessIdAndSupplierIdOrderByPurchaseDateAscIdAsc(businessId, supplier.getId());
            for (Purchase p : openPurchases) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
                BigDecimal due = p.getTotalAmount().subtract(p.getPaidAmount());
                if (due.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal alloc = remaining.min(due);
                    allocateToPurchase(businessId, saved.getId(), p, alloc);
                    remaining = remaining.subtract(alloc);
                }
            }
        }

        BigDecimal newBalance = supplier.getOutstandingBalance().subtract(amount);
        supplier.setTotalPaid(supplier.getTotalPaid().add(amount));
        supplier.setOutstandingBalance(newBalance);
        supplierRepository.save(supplier);

        SupplierLedger entry = new SupplierLedger();
        entry.setBusinessId(businessId);
        entry.setSupplierId(supplier.getId());
        entry.setEntryType("DEBIT_PAYMENT");
        entry.setReferenceType("PAYMENT");
        entry.setReferenceId(saved.getId());
        entry.setCreditAmount(BigDecimal.ZERO);
        entry.setDebitAmount(amount);
        entry.setBalanceAfter(newBalance);
        entry.setDescription("Supplier payment (" + method + ")");
        supplierLedgerRepository.save(entry);

        return new PaymentResponse(
                saved.getId(), "SUPPLIER", supplier.getId(), supplier.getName(),
                saved.getAmount(), saved.getPaymentMethod(), saved.getReferenceNumber(),
                saved.getPaymentDate(), saved.getNotes(), saved.getCreatedAt()
        );
    }

    private void allocateToSale(Long businessId, Long paymentId, Sale sale, BigDecimal allocAmount) {
        BigDecimal newPaid = sale.getPaidAmount().add(allocAmount);
        sale.setPaidAmount(newPaid);
        sale.setPaymentStatus(newPaid.compareTo(sale.getTotalAmount()) >= 0 ? "PAID" : "PARTIAL");
        saleRepository.save(sale);

        PaymentAllocation alloc = new PaymentAllocation();
        alloc.setBusinessId(businessId);
        alloc.setPaymentId(paymentId);
        alloc.setSaleId(sale.getId());
        alloc.setAllocatedAmount(allocAmount);
        allocationRepository.save(alloc);
    }

    private void allocateToPurchase(Long businessId, Long paymentId, Purchase purchase, BigDecimal allocAmount) {
        BigDecimal newPaid = purchase.getPaidAmount().add(allocAmount);
        purchase.setPaidAmount(newPaid);
        purchase.setPaymentStatus(newPaid.compareTo(purchase.getTotalAmount()) >= 0 ? "PAID" : "PARTIAL");
        purchaseRepository.save(purchase);

        PaymentAllocation alloc = new PaymentAllocation();
        alloc.setBusinessId(businessId);
        alloc.setPaymentId(paymentId);
        alloc.setPurchaseId(purchase.getId());
        alloc.setAllocatedAmount(allocAmount);
        allocationRepository.save(alloc);
    }
}
