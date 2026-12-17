package com.vyapaarflow.service;

import com.vyapaarflow.dto.erp.TransactionDtos.SaleLineRequest;
import com.vyapaarflow.dto.erp.TransactionDtos.SaleRequest;
import com.vyapaarflow.dto.erp.TransactionDtos.SaleResponse;
import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SaleServiceTest {

    @Mock private SaleRepository saleRepository;
    @Mock private SaleItemRepository saleItemRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ProductRepository productRepository;
    @Mock private StockMovementRepository stockMovementRepository;
    @Mock private CustomerLedgerRepository customerLedgerRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private PaymentAllocationRepository allocationRepository;
    @Mock private BusinessRepository businessRepository;
    @Mock private BusinessSettingsRepository settingsRepository;
    @Mock private TenantContext tenantContext;

    private SaleService saleService;
    private BusinessSettings settings;

    @BeforeEach
    void setUp() {
        saleService = new SaleService(
                saleRepository, saleItemRepository, customerRepository, productRepository,
                stockMovementRepository, customerLedgerRepository, paymentRepository,
                allocationRepository, businessRepository, settingsRepository, tenantContext);

        when(tenantContext.getCurrentBusinessId()).thenReturn(1L);
        when(tenantContext.getCurrentUserId()).thenReturn(10L);

        settings = new BusinessSettings();
        settings.setBusinessId(1L);
        settings.setCurrencyCode("INR");
        settings.setDefaultCreditDays(15);
        settings.setAllowNegativeStock(false);
        settings.setTaxEnabled(false);
        settings.setDefaultTaxRate(new BigDecimal("18.00"));
        when(settingsRepository.findByBusinessId(1L)).thenReturn(Optional.of(settings));
    }

    @Test
    void createSaleUsesAuthoritativeSellingPriceAndBigDecimalTaxIgnoringClientOverrides() {
        Product p1 = product(101L, "Rice", "100.00", "150.00", "20.000", true);
        Product p2 = product(102L, "Oil", "80.00", "125.50", "10.000", true);
        when(productRepository.findByIdAndBusinessId(101L, 1L)).thenReturn(Optional.of(p1));
        when(productRepository.findByIdAndBusinessId(102L, 1L)).thenReturn(Optional.of(p2));

        settings.setTaxEnabled(true);
        settings.setDefaultTaxRate(new BigDecimal("18.00"));

        Sale[] persistedRef = new Sale[1];
        when(saleRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(eq(1L), any())).thenReturn(false);
        when(saleRepository.save(any(Sale.class))).thenAnswer(inv -> {
            Sale s = inv.getArgument(0);
            setSaleId(s, 55L);
            persistedRef[0] = s;
            return s;
        });
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(saleRepository.findByIdAndBusinessId(55L, 1L)).thenAnswer(inv -> Optional.of(persistedRef[0]));
        when(saleItemRepository.findAllByBusinessIdAndSaleId(1L, 55L)).thenReturn(List.of());

        // Client passes tampered unitPrice (1.00 / 2.00) and tampered taxAmount (0.00)
        SaleRequest req = new SaleRequest(
                null, "INV-AUTO-1", LocalDate.of(2026, 12, 16),
                new BigDecimal("10.00"), new BigDecimal("0.00"),
                "CASH", null, null, "Test",
                List.of(
                        new SaleLineRequest(101L, new BigDecimal("2.500"), new BigDecimal("1.00")),
                        new SaleLineRequest(102L, new BigDecimal("1.500"), new BigDecimal("2.00"))
                )
        );

        SaleResponse response = saleService.createSale(req);
        assertEquals(new BigDecimal("652.84"), response.totalAmount());

        ArgumentCaptor<Sale> saleCaptor = ArgumentCaptor.forClass(Sale.class);
        verify(saleRepository).save(saleCaptor.capture());
        Sale persisted = saleCaptor.getValue();

        // 2.5 * 150.00 = 375.00; 1.5 * 125.50 = 188.25 -> subtotal = 563.25
        // taxable = 563.25 - 10.00 = 553.25; tax (18%) = 99.59 (99.585 HALF_UP) -> total = 652.84
        assertEquals(new BigDecimal("563.25"), persisted.getSubtotal());
        assertEquals(new BigDecimal("10.00"), persisted.getDiscountAmount());
        assertEquals(new BigDecimal("99.59"), persisted.getTaxAmount());
        assertEquals(new BigDecimal("652.84"), persisted.getTotalAmount());
        assertEquals(new BigDecimal("652.84"), persisted.getPaidAmount());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SaleItem>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(saleItemRepository).saveAll(itemsCaptor.capture());
        List<SaleItem> items = itemsCaptor.getValue();
        assertEquals(2, items.size());
        assertEquals(new BigDecimal("150.00"), items.get(0).getUnitPrice());
        assertEquals(new BigDecimal("100.00"), items.get(0).getCostSnapshot());
        assertEquals(new BigDecimal("375.00"), items.get(0).getLineTotal());
        assertEquals(new BigDecimal("125.50"), items.get(1).getUnitPrice());
        assertEquals(new BigDecimal("188.25"), items.get(1).getLineTotal());
    }

    @Test
    void createSaleForcesZeroTaxWhenTaxDisabledEvenIfClientProvidesTaxAmount() {
        Product p = product(101L, "Sugar", "40.00", "55.00", "10.000", true);
        when(productRepository.findByIdAndBusinessId(101L, 1L)).thenReturn(Optional.of(p));
        settings.setTaxEnabled(false);
        settings.setDefaultTaxRate(new BigDecimal("18.00"));

        Sale[] persistedRef = new Sale[1];
        when(saleRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(eq(1L), any())).thenReturn(false);
        when(saleRepository.save(any(Sale.class))).thenAnswer(inv -> {
            Sale s = inv.getArgument(0);
            setSaleId(s, 77L);
            persistedRef[0] = s;
            return s;
        });
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(saleRepository.findByIdAndBusinessId(77L, 1L)).thenAnswer(inv -> Optional.of(persistedRef[0]));
        when(saleItemRepository.findAllByBusinessIdAndSaleId(1L, 77L)).thenReturn(List.of());

        SaleRequest req = new SaleRequest(
                null, "INV-NOTAX-1", LocalDate.of(2026, 12, 16),
                BigDecimal.ZERO, new BigDecimal("99.00"),
                "UPI", null, null, null,
                List.of(new SaleLineRequest(101L, new BigDecimal("2.000"), null))
        );

        saleService.createSale(req);

        ArgumentCaptor<Sale> saleCaptor = ArgumentCaptor.forClass(Sale.class);
        verify(saleRepository).save(saleCaptor.capture());
        Sale persisted = saleCaptor.getValue();
        assertEquals(new BigDecimal("110.00"), persisted.getSubtotal());
        assertEquals(new BigDecimal("0.00"), persisted.getTaxAmount());
        assertEquals(new BigDecimal("110.00"), persisted.getTotalAmount());
    }

    @Test
    void createSaleRejectsInactiveProductAndInvalidAmounts() {
        Product inactive = product(201L, "Old Item", "10.00", "20.00", "5.000", false);
        when(productRepository.findByIdAndBusinessId(201L, 1L)).thenReturn(Optional.of(inactive));

        SaleRequest inactiveReq = new SaleRequest(
                null, null, null, BigDecimal.ZERO, null, "CASH", null, null, null,
                List.of(new SaleLineRequest(201L, BigDecimal.ONE, null))
        );
        assertThrows(BadRequestException.class, () -> saleService.createSale(inactiveReq));

        Product active = product(202L, "Active Item", "10.00", "20.00", "5.000", true);
        when(productRepository.findByIdAndBusinessId(202L, 1L)).thenReturn(Optional.of(active));

        SaleRequest zeroQtyReq = new SaleRequest(
                null, null, null, BigDecimal.ZERO, null, "CASH", null, null, null,
                List.of(new SaleLineRequest(202L, BigDecimal.ZERO, null))
        );
        assertThrows(BadRequestException.class, () -> saleService.createSale(zeroQtyReq));

        SaleRequest negDiscountReq = new SaleRequest(
                null, null, null, new BigDecimal("-5.00"), null, "CASH", null, null, null,
                List.of(new SaleLineRequest(202L, BigDecimal.ONE, null))
        );
        assertThrows(BadRequestException.class, () -> saleService.createSale(negDiscountReq));

        SaleRequest overDiscountReq = new SaleRequest(
                null, null, null, new BigDecimal("25.00"), null, "CASH", null, null, null,
                List.of(new SaleLineRequest(202L, BigDecimal.ONE, null))
        );
        assertThrows(BadRequestException.class, () -> saleService.createSale(overDiscountReq));

        verify(saleRepository, never()).save(any());
        verify(saleItemRepository, never()).saveAll(anyList());
    }

    private static Product product(Long id, String name, String cost, String sell, String stock, boolean active) {
        Product p = new Product();
        try {
            var field = Product.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(p, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        p.setBusinessId(1L);
        p.setSku("SKU-" + id);
        p.setName(name);
        p.setUnit("PCS");
        p.setPurchasePrice(new BigDecimal(cost));
        p.setSellingPrice(new BigDecimal(sell));
        p.setCurrentStock(new BigDecimal(stock));
        p.setMinStockLevel(new BigDecimal("1.000"));
        p.setActive(active);
        return p;
    }

    private static void setSaleId(Sale s, Long id) {
        try {
            var field = Sale.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(s, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
