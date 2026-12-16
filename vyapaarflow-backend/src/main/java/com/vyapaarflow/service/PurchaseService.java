package com.vyapaarflow.service;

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
public class PurchaseService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final PurchaseRepository purchaseRepository;
    private final PurchaseItemRepository purchaseItemRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final SupplierLedgerRepository supplierLedgerRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final TenantContext tenantContext;

    public PurchaseService(
            PurchaseRepository purchaseRepository,
            PurchaseItemRepository purchaseItemRepository,
            SupplierRepository supplierRepository,
            ProductRepository productRepository,
            StockMovementRepository stockMovementRepository,
            SupplierLedgerRepository supplierLedgerRepository,
            PaymentRepository paymentRepository,
            PaymentAllocationRepository allocationRepository,
            TenantContext tenantContext) {
        this.purchaseRepository = purchaseRepository;
        this.purchaseItemRepository = purchaseItemRepository;
        this.supplierRepository = supplierRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.supplierLedgerRepository = supplierLedgerRepository;
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.tenantContext = tenantContext;
    }

    public List<PurchaseResponse> listPurchases() {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<Long, String> supplierNames = new HashMap<>();
        for (Supplier s : supplierRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            supplierNames.put(s.getId(), s.getName());
        }
        return purchaseRepository.findAllByBusinessIdOrderByPurchaseDateDescIdDesc(businessId).stream()
                .map(p -> toResponse(p, supplierNames.getOrDefault(p.getSupplierId(), "Unknown"),
                        purchaseItemRepository.findAllByBusinessIdAndPurchaseId(businessId, p.getId())))
                .toList();
    }

    public PurchaseResponse getPurchase(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Purchase p = purchaseRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase record not found."));
        String supplierName = supplierRepository.findByIdAndBusinessId(p.getSupplierId(), businessId)
                .map(Supplier::getName).orElse("Unknown");
        return toResponse(p, supplierName, purchaseItemRepository.findAllByBusinessIdAndPurchaseId(businessId, p.getId()));
    }

    @Transactional
    public PurchaseResponse createPurchase(PurchaseRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();

        Supplier supplier = supplierRepository.findByIdAndBusinessId(req.supplierId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        LocalDate date = req.purchaseDate() != null ? req.purchaseDate() : LocalDate.now(BIZ_ZONE);
        String invoiceNo = req.invoiceNumber() != null && !req.invoiceNumber().isBlank()
                ? req.invoiceNumber().trim().toUpperCase(Locale.ROOT)
                : "PUR-" + date.toString().replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);

        if (purchaseRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(businessId, invoiceNo)) {
            throw new ConflictException("Purchase invoice number '" + invoiceNo + "' already exists.");
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        List<PurchaseItem> items = new ArrayList<>();
        List<Product> updatedProducts = new ArrayList<>();
        List<StockMovement> movements = new ArrayList<>();

        for (PurchaseLineRequest line : req.items()) {
            Product product = productRepository.findByIdAndBusinessId(line.productId(), businessId)
                    .orElseThrow(() -> new ResourceNotFoundException("Product ID " + line.productId() + " not found."));

            BigDecimal lineTotal = line.quantity().multiply(line.unitCost()).setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(lineTotal);

            // Weighted average cost calculation
            BigDecimal oldStock = product.getCurrentStock().max(BigDecimal.ZERO);
            BigDecimal newStock = product.getCurrentStock().add(line.quantity());
            if (oldStock.add(line.quantity()).compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal totalValue = oldStock.multiply(product.getPurchasePrice())
                        .add(line.quantity().multiply(line.unitCost()));
                BigDecimal avgCost = totalValue.divide(oldStock.add(line.quantity()), 2, RoundingMode.HALF_UP);
                product.setPurchasePrice(avgCost);
            } else {
                product.setPurchasePrice(line.unitCost());
            }
            product.setCurrentStock(newStock);
            updatedProducts.add(product);

            PurchaseItem item = new PurchaseItem();
            item.setBusinessId(businessId);
            item.setProductId(product.getId());
            item.setProductNameSnapshot(product.getName());
            item.setQuantity(line.quantity());
            item.setUnitCost(line.unitCost());
            item.setLineTotal(lineTotal);
            items.add(item);

            StockMovement mv = new StockMovement();
            mv.setBusinessId(businessId);
            mv.setProductId(product.getId());
            mv.setMovementType("PURCHASE_IN");
            mv.setQuantityChange(line.quantity());
            mv.setBalanceAfter(newStock);
            mv.setUnitCost(line.unitCost());
            mv.setReferenceType("PURCHASE");
            mv.setNotes("Purchase " + invoiceNo + " from " + supplier.getName());
            mv.setCreatedByUserId(userId);
            movements.add(mv);
        }

        BigDecimal tax = req.taxAmount() != null ? req.taxAmount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal total = subtotal.add(tax).setScale(2, RoundingMode.HALF_UP);
        BigDecimal paid = req.paidAmount() != null ? req.paidAmount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;

        if (paid.compareTo(total) > 0) {
            throw new BadRequestException("Paid amount cannot exceed purchase total (" + total + ").");
        }

        String payStatus = paid.compareTo(BigDecimal.ZERO) == 0 ? "UNPAID"
                : paid.compareTo(total) >= 0 ? "PAID" : "PARTIAL";

        Purchase purchase = new Purchase();
        purchase.setBusinessId(businessId);
        purchase.setSupplierId(supplier.getId());
        purchase.setInvoiceNumber(invoiceNo);
        purchase.setPurchaseDate(date);
        purchase.setSubtotal(subtotal);
        purchase.setTaxAmount(tax);
        purchase.setTotalAmount(total);
        purchase.setPaidAmount(paid);
        purchase.setPaymentStatus(payStatus);
        purchase.setNotes(req.notes() != null ? req.notes().trim() : null);
        purchase.setCreatedByUserId(userId);
        Purchase savedPurchase = purchaseRepository.save(purchase);

        productRepository.saveAll(updatedProducts);
        for (PurchaseItem it : items) {
            it.setPurchaseId(savedPurchase.getId());
        }
        purchaseItemRepository.saveAll(items);
        for (StockMovement mv : movements) {
            mv.setReferenceId(savedPurchase.getId());
        }
        stockMovementRepository.saveAll(movements);

        // Supplier ledger: CREDIT_PURCHASE increases supplier payable balance
        BigDecimal newSupplierBalance = supplier.getOutstandingBalance().add(total);
        supplier.setTotalPurchases(supplier.getTotalPurchases().add(total));
        supplier.setOutstandingBalance(newSupplierBalance);

        SupplierLedger creditEntry = new SupplierLedger();
        creditEntry.setBusinessId(businessId);
        creditEntry.setSupplierId(supplier.getId());
        creditEntry.setEntryType("CREDIT_PURCHASE");
        creditEntry.setReferenceType("PURCHASE");
        creditEntry.setReferenceId(savedPurchase.getId());
        creditEntry.setCreditAmount(total);
        creditEntry.setDebitAmount(BigDecimal.ZERO);
        creditEntry.setBalanceAfter(newSupplierBalance);
        creditEntry.setDescription("Purchase " + invoiceNo);
        supplierLedgerRepository.save(creditEntry);

        if (paid.compareTo(BigDecimal.ZERO) > 0) {
            String method = req.paymentMethod() != null && !req.paymentMethod().isBlank()
                    ? req.paymentMethod().trim().toUpperCase(Locale.ROOT) : "CASH";
            Payment payment = new Payment();
            payment.setBusinessId(businessId);
            payment.setPartyType("SUPPLIER");
            payment.setSupplierId(supplier.getId());
            payment.setAmount(paid);
            payment.setPaymentMethod(method);
            payment.setPaymentDate(date);
            payment.setNotes("Payment at purchase " + invoiceNo);
            payment.setCreatedByUserId(userId);
            Payment savedPayment = paymentRepository.save(payment);

            PaymentAllocation alloc = new PaymentAllocation();
            alloc.setBusinessId(businessId);
            alloc.setPaymentId(savedPayment.getId());
            alloc.setPurchaseId(savedPurchase.getId());
            alloc.setAllocatedAmount(paid);
            allocationRepository.save(alloc);

            BigDecimal afterPay = newSupplierBalance.subtract(paid);
            supplier.setTotalPaid(supplier.getTotalPaid().add(paid));
            supplier.setOutstandingBalance(afterPay);

            SupplierLedger debitEntry = new SupplierLedger();
            debitEntry.setBusinessId(businessId);
            debitEntry.setSupplierId(supplier.getId());
            debitEntry.setEntryType("DEBIT_PAYMENT");
            debitEntry.setReferenceType("PAYMENT");
            debitEntry.setReferenceId(savedPayment.getId());
            debitEntry.setCreditAmount(BigDecimal.ZERO);
            debitEntry.setDebitAmount(paid);
            debitEntry.setBalanceAfter(afterPay);
            debitEntry.setDescription("Paid on purchase " + invoiceNo + " (" + method + ")");
            supplierLedgerRepository.save(debitEntry);
        }

        supplierRepository.save(supplier);
        return getPurchase(savedPurchase.getId());
    }

    private PurchaseResponse toResponse(Purchase p, String supplierName, List<PurchaseItem> items) {
        return new PurchaseResponse(
                p.getId(), p.getSupplierId(), supplierName, p.getInvoiceNumber(), p.getPurchaseDate(),
                p.getSubtotal(), p.getTaxAmount(), p.getTotalAmount(), p.getPaidAmount(),
                p.getTotalAmount().subtract(p.getPaidAmount()), p.getPaymentStatus(), p.getNotes(), p.getCreatedAt(),
                items.stream().map(i -> new PurchaseItemResponse(
                        i.getId(), i.getProductId(), i.getProductNameSnapshot(),
                        i.getQuantity(), i.getUnitCost(), i.getLineTotal())).toList()
        );
    }
}
