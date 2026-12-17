package com.vyapaarflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.ai.provider.OllamaAiProvider;
import com.vyapaarflow.dto.AnalyticsGraphDtos.*;
import com.vyapaarflow.entity.Business;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsGraphServiceTest {

    @Mock private BusinessRepository businessRepository;
    @Mock private BusinessSettingsRepository settingsRepository;
    @Mock private SaleRepository saleRepository;
    @Mock private SaleItemRepository saleItemRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private ProductRepository productRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private SupplierRepository supplierRepository;
    @Mock private TenantContext tenantContext;
    @Mock private OllamaAiProvider ollamaAiProvider;

    private AnalyticsGraphService service;

    @BeforeEach
    void setUp() {
        service = new AnalyticsGraphService(
                businessRepository, settingsRepository, saleRepository, saleItemRepository,
                paymentRepository, expenseRepository, productRepository, customerRepository,
                supplierRepository, tenantContext, ollamaAiProvider, new ObjectMapper());
    }

    @Test
    void rejectsDisallowedChartKeysTypesAndInvalidJsonFromAi() {
        ChartDatasetResponse multiSeries = new ChartDatasetResponse(
                "salesTrend", "Sales", "Sub", "LINE", "INR", "CURRENCY",
                List.of("2026-12-01"),
                List.of(
                        new SeriesItem("Sales", List.of(new BigDecimal("100.00"))),
                        new SeriesItem("Collections", List.of(new BigDecimal("50.00")))
                ),
                "Empty"
        );
        Map<String, ChartDatasetResponse> available = Map.of("salesTrend", multiSeries);

        assertThrows(IllegalArgumentException.class, () ->
                service.parseAndValidateAiSelection("SELECT * FROM sale;", available));
        assertThrows(IllegalArgumentException.class, () ->
                service.parseAndValidateAiSelection(
                        "{\"chartKey\":\"hackedTable\",\"chartType\":\"BAR\",\"explanation\":\"ok\"}", available));
        assertThrows(IllegalArgumentException.class, () ->
                service.parseAndValidateAiSelection(
                        "{\"chartKey\":\"salesTrend\",\"chartType\":\"RADAR_3D\",\"explanation\":\"ok\"}", available));
        assertThrows(IllegalArgumentException.class, () ->
                service.parseAndValidateAiSelection(
                        "{\"chartKey\":\"salesTrend\",\"chartType\":\"DOUGHNUT\",\"explanation\":\"ok\"}", available));
    }

    @Test
    void fallsBackToDeterministicVerifiedChartWhenAiConfigIsInvalid() {
        when(tenantContext.getCurrentBusinessId()).thenReturn(1L);
        Business b = new Business();
        b.setId(1L);
        b.setBusinessName("Demo Store");
        BusinessSettings settings = new BusinessSettings();
        settings.setBusinessId(1L);
        settings.setCurrencyCode("INR");
        when(businessRepository.findById(1L)).thenReturn(Optional.of(b));
        when(settingsRepository.findByBusinessId(1L)).thenReturn(Optional.of(settings));
        when(saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(1L)).thenReturn(List.of());
        when(paymentRepository.findAllByBusinessIdOrderByPaymentDateDescIdDesc(1L)).thenReturn(List.of());
        when(expenseRepository.findAllByBusinessIdOrderByExpenseDateDescIdDesc(1L)).thenReturn(List.of());
        when(productRepository.findAllByBusinessIdOrderByNameAsc(1L)).thenReturn(List.of());
        when(customerRepository.findAllByBusinessIdOrderByNameAsc(1L)).thenReturn(List.of());
        when(supplierRepository.findAllByBusinessIdOrderByNameAsc(1L)).thenReturn(List.of());
        when(saleItemRepository.findAllByBusinessId(1L)).thenReturn(List.of());

        when(ollamaAiProvider.isAvailable()).thenReturn(true);
        when(ollamaAiProvider.generateRawPrompt(anyString(), anyInt()))
                .thenReturn("{\"chartKey\":\"unknown\",\"chartType\":\"BAR\",\"explanation\":\"fake\"}");

        AiChartResponse resp = service.analyzeWithAiChart(new AiChartRequest("Show receivables ageing", "30d"));
        assertTrue(resp.fallbackUsed());
        assertFalse(resp.llmEnhanced());
        assertEquals("receivablesAgeing", resp.selectedChartKey());
        assertEquals("DETERMINISTIC_FALLBACK", resp.providerUsed());
    }
}
