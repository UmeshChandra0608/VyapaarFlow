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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class SaleService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");

    private final SaleRepository saleRepository;
    private final SaleItemRepository saleItemRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final CustomerLedgerRepository customerLedgerRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final TenantContext tenantContext;

    public SaleService(
            SaleRepository saleRepository,
            SaleItemRepository saleItemRepository,
            CustomerRepository customerRepository,
            ProductRepository productRepository,
            StockMovementRepository stockMovementRepository,
            CustomerLedgerRepository customerLedgerRepository,
            PaymentRepository paymentRepository,
            PaymentAllocationRepository allocationRepository,
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            TenantContext tenantContext) {
        this.saleRepository = saleRepository;
        this.saleItemRepository = saleItemRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.customerLedgerRepository = customerLedgerRepository;
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.tenantContext = tenantContext;
    }

    public List<SaleResponse> listSales() {
        Long businessId = tenantContext.getCurrentBusinessId();
        Map<Long, String> customerNames = new HashMap<>();
        for (Customer c : customerRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            customerNames.put(c.getId(), c.getName());
        }
        return saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId).stream()
                .map(s -> toResponse(s, s.getCustomerId() != null
                                ? customerNames.getOrDefault(s.getCustomerId(), "Customer")
                                : "Walk-in Customer",
                        saleItemRepository.findAllByBusinessIdAndSaleId(businessId, s.getId())))
                .toList();
    }

    public SaleResponse getSale(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Sale s = saleRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Sale invoice not found."));
        String customerName = s.getCustomerId() != null
                ? customerRepository.findByIdAndBusinessId(s.getCustomerId(), businessId)
                        .map(Customer::getName).orElse("Customer")
                : "Walk-in Customer";
        return toResponse(s, customerName, saleItemRepository.findAllByBusinessIdAndSaleId(businessId, s.getId()));
    }

    public InvoiceResponse getInvoice(Long saleId) {
        Long businessId = tenantContext.getCurrentBusinessId();
        SaleResponse sale = getSale(saleId);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found."));
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        return new InvoiceResponse(
                business.getBusinessName(),
                business.getAddress(),
                business.getPhone(),
                business.getGstNumber(),
                settings.getUpiId(),
                settings.getCurrencyCode(),
                sale
        );
    }

    @Transactional
    public SaleResponse createSale(SaleRequest req) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();

        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        Customer customer = null;
        if (req.customerId() != null) {
            customer = customerRepository.findByIdAndBusinessId(req.customerId(), businessId)
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        }

        LocalDate saleDate = req.saleDate() != null ? req.saleDate() : LocalDate.now(BIZ_ZONE);
        String invoiceNo = req.invoiceNumber() != null && !req.invoiceNumber().isBlank()
                ? req.invoiceNumber().trim().toUpperCase(Locale.ROOT)
                : "INV-" + saleDate.toString().replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);

        if (saleRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(businessId, invoiceNo)) {
            throw new ConflictException("Invoice number '" + invoiceNo + "' already exists.");
        }

        BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<SaleItem> saleItems = new ArrayList<>();
        List<Product> updatedProducts = new ArrayList<>();
        List<StockMovement> movements = new ArrayList<>();

        for (SaleLineRequest line : req.items()) {
            if (line.quantity() == null) {
                throw new BadRequestException("Quantity is required for each sale item.");
            }
            BigDecimal quantity = line.quantity().setScale(3, RoundingMode.HALF_UP);
            if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BadRequestException("Quantity must be greater than zero.");
            }

            Product product = productRepository.findByIdAndBusinessId(line.productId(), businessId)
                    .orElseThrow(() -> new ResourceNotFoundException("Product ID " + line.productId() + " not found."));
            if (!product.isActive()) {
                throw new BadRequestException("Product '" + product.getName() + "' is inactive and cannot be sold.");
            }
            if (product.getSellingPrice() == null || product.getSellingPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BadRequestException("Product '" + product.getName() + "' does not have a valid selling price.");
            }

            BigDecimal newStock = product.getCurrentStock().subtract(quantity);
            if (newStock.compareTo(BigDecimal.ZERO) < 0 && !settings.isAllowNegativeStock()) {
                throw new BadRequestException("Insufficient stock for '" + product.getName()
                        + "'. Available: " + product.getCurrentStock() + " " + product.getUnit());
            }

            // Always use the product's saved selling price as authoritative rate (never client-supplied unitPrice)
            BigDecimal unitPrice = product.getSellingPrice().setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineTotal = quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
            BigDecimal costSnapshot = product.getPurchasePrice().setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineCogs = quantity.multiply(costSnapshot).setScale(2, RoundingMode.HALF_UP);

            subtotal = subtotal.add(lineTotal).setScale(2, RoundingMode.HALF_UP);
            product.setCurrentStock(newStock);
            updatedProducts.add(product);

            SaleItem item = new SaleItem();
            item.setBusinessId(businessId);
            item.setProductId(product.getId());
            item.setProductNameSnapshot(product.getName());
            item.setQuantity(quantity);
            item.setUnitPrice(unitPrice);
            item.setCostSnapshot(costSnapshot);
            item.setLineTotal(lineTotal);
            item.setLineCogs(lineCogs);
            saleItems.add(item);

            StockMovement mv = new StockMovement();
            mv.setBusinessId(businessId);
            mv.setProductId(product.getId());
            mv.setMovementType("SALE_OUT");
            mv.setQuantityChange(quantity.negate());
            mv.setBalanceAfter(newStock);
            mv.setUnitCost(costSnapshot);
            mv.setReferenceType("SALE");
            mv.setNotes("Sale " + invoiceNo);
            mv.setCreatedByUserId(userId);
            movements.add(mv);
        }

        BigDecimal discount = req.discountAmount() != null
                ? req.discountAmount().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (discount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("Discount cannot be negative.");
        }
        if (discount.compareTo(subtotal) > 0) {
            throw new BadRequestException("Discount cannot exceed subtotal (" + subtotal + ").");
        }

        // Authoritative tax calculation derived from business settings (never client-supplied taxAmount)
        BigDecimal taxable = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax;
        if (settings.isTaxEnabled()
                && settings.getDefaultTaxRate() != null
                && settings.getDefaultTaxRate().compareTo(BigDecimal.ZERO) > 0) {
            tax = taxable.multiply(settings.getDefaultTaxRate())
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else {
            tax = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal totalAmount = taxable.add(tax).setScale(2, RoundingMode.HALF_UP);
        String method = req.paymentMethod().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("CASH", "UPI", "CREDIT", "BANK_TRANSFER").contains(method)) {
            throw new BadRequestException("Payment method must be CASH, UPI, CREDIT, or BANK_TRANSFER.");
        }

        BigDecimal paidAmount;
        if (req.paidAmount() != null) {
            paidAmount = req.paidAmount().setScale(2, RoundingMode.HALF_UP);
        } else if ("CREDIT".equals(method)) {
            paidAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        } else {
            paidAmount = totalAmount;
        }

        if (paidAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("Paid amount cannot be negative.");
        }
        if (paidAmount.compareTo(totalAmount) > 0) {
            throw new BadRequestException("Paid amount cannot exceed total invoice amount (" + totalAmount + ").");
        }

        if (paidAmount.compareTo(totalAmount) < 0 && customer == null) {
            throw new BadRequestException("Select a customer for credit or partial-payment sales.");
        }

        String paymentStatus = paidAmount.compareTo(totalAmount) >= 0 ? "PAID"
                : paidAmount.compareTo(BigDecimal.ZERO) > 0 ? "PARTIAL" : "CREDIT";

        LocalDate dueDate = req.dueDate();
        if (dueDate == null && !"PAID".equals(paymentStatus)) {
            dueDate = saleDate.plusDays(settings.getDefaultCreditDays());
        }

        Sale sale = new Sale();
        sale.setBusinessId(businessId);
        sale.setCustomerId(customer != null ? customer.getId() : null);
        sale.setInvoiceNumber(invoiceNo);
        sale.setSaleDate(saleDate);
        sale.setSubtotal(subtotal);
        sale.setDiscountAmount(discount);
        sale.setTaxAmount(tax);
        sale.setTotalAmount(totalAmount);
        sale.setPaidAmount(paidAmount);
        sale.setPaymentMethod(method);
        sale.setPaymentStatus(paymentStatus);
        sale.setDueDate(dueDate);
        sale.setNotes(req.notes() != null ? req.notes().trim() : null);
        sale.setCreatedByUserId(userId);
        Sale savedSale = saleRepository.save(sale);

        productRepository.saveAll(updatedProducts);
        for (SaleItem item : saleItems) {
            item.setSaleId(savedSale.getId());
        }
        saleItemRepository.saveAll(saleItems);
        for (StockMovement mv : movements) {
            mv.setReferenceId(savedSale.getId());
        }
        stockMovementRepository.saveAll(movements);

        if (customer != null) {
            BigDecimal balanceAfterDebit = customer.getOutstandingBalance().add(totalAmount);
            customer.setTotalPurchases(customer.getTotalPurchases().add(totalAmount));
            customer.setOutstandingBalance(balanceAfterDebit);
            customer.setLastPurchaseAt(Instant.now());

            CustomerLedger debit = new CustomerLedger();
            debit.setBusinessId(businessId);
            debit.setCustomerId(customer.getId());
            debit.setEntryType("DEBIT_SALE");
            debit.setReferenceType("SALE");
            debit.setReferenceId(savedSale.getId());
            debit.setDebitAmount(totalAmount);
            debit.setCreditAmount(BigDecimal.ZERO);
            debit.setBalanceAfter(balanceAfterDebit);
            debit.setDescription("Sale Invoice " + invoiceNo);
            customerLedgerRepository.save(debit);

            if (paidAmount.compareTo(BigDecimal.ZERO) > 0) {
                Payment payment = recordPaymentAndAllocation(businessId, userId, customer.getId(),
                        savedSale.getId(), paidAmount, "CREDIT".equals(method) ? "CASH" : method, saleDate, invoiceNo);

                BigDecimal balanceAfterPay = balanceAfterDebit.subtract(paidAmount);
                customer.setTotalPayments(customer.getTotalPayments().add(paidAmount));
                customer.setOutstandingBalance(balanceAfterPay);

                CustomerLedger credit = new CustomerLedger();
                credit.setBusinessId(businessId);
                credit.setCustomerId(customer.getId());
                credit.setEntryType("CREDIT_PAYMENT");
                credit.setReferenceType("PAYMENT");
                credit.setReferenceId(payment.getId());
                credit.setDebitAmount(BigDecimal.ZERO);
                credit.setCreditAmount(paidAmount);
                credit.setBalanceAfter(balanceAfterPay);
                credit.setDescription("Payment on Invoice " + invoiceNo);
                customerLedgerRepository.save(credit);
            }
            customerRepository.save(customer);
        } else if (paidAmount.compareTo(BigDecimal.ZERO) > 0) {
            recordPaymentAndAllocation(businessId, userId, null, savedSale.getId(),
                    paidAmount, method, saleDate, invoiceNo);
        }

        return getSale(savedSale.getId());
    }

    private Payment recordPaymentAndAllocation(
            Long businessId, Long userId, Long customerId, Long saleId,
            BigDecimal amount, String method, LocalDate date, String invoiceNo) {
        Payment payment = new Payment();
        payment.setBusinessId(businessId);
        payment.setPartyType("CUSTOMER");
        payment.setCustomerId(customerId);
        payment.setAmount(amount);
        payment.setPaymentMethod(method);
        payment.setPaymentDate(date);
        payment.setNotes("Receipt at sale " + invoiceNo);
        payment.setCreatedByUserId(userId);
        Payment saved = paymentRepository.save(payment);

        PaymentAllocation alloc = new PaymentAllocation();
        alloc.setBusinessId(businessId);
        alloc.setPaymentId(saved.getId());
        alloc.setSaleId(saleId);
        alloc.setAllocatedAmount(amount);
        allocationRepository.save(alloc);
        return saved;
    }

    private SaleResponse toResponse(Sale s, String customerName, List<SaleItem> items) {
        return new SaleResponse(
                s.getId(), s.getCustomerId(), customerName, s.getInvoiceNumber(), s.getSaleDate(),
                s.getSubtotal(), s.getDiscountAmount(), s.getTaxAmount(), s.getTotalAmount(),
                s.getPaidAmount(), s.getTotalAmount().subtract(s.getPaidAmount()),
                s.getPaymentMethod(), s.getPaymentStatus(), s.getDueDate(), s.getNotes(), s.getCreatedAt(),
                items.stream().map(i -> new SaleItemResponse(
                        i.getId(), i.getProductId(), i.getProductNameSnapshot(), i.getQuantity(),
                        i.getUnitPrice(), i.getCostSnapshot(), i.getLineTotal(), i.getLineCogs())).toList()
        );
    }
}
