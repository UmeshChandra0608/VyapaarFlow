package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.AiChatRequest;
import com.vyapaarflow.ai.dto.AiChatResponse;
import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import com.vyapaarflow.ai.provider.AiProvider;
import com.vyapaarflow.ai.provider.DeterministicFallbackAiProvider;
import com.vyapaarflow.ai.provider.OllamaAiProvider;
import com.vyapaarflow.entity.AiInteraction;
import com.vyapaarflow.repository.AiInteractionRepository;
import com.vyapaarflow.security.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAssistantServiceTest {

    @Mock
    private BusinessDataContextProvider contextProvider;
    @Mock
    private OllamaAiProvider ollamaAiProvider;
    @Mock
    private AiInteractionRepository interactionRepository;
    @Mock
    private TenantContext tenantContext;

    private AiAssistantService aiAssistantService;

    @BeforeEach
    void setUp() {
        DeterministicFinancialCalculator calculator = new DeterministicFinancialCalculator();
        aiAssistantService = new AiAssistantService(
                contextProvider,
                calculator,
                new AiIntentClassifier(calculator),
                ollamaAiProvider,
                new DeterministicFallbackAiProvider(),
                interactionRepository,
                tenantContext
        );
    }

    @Test
    void usesDeterministicFallbackWhenOllamaIsUnavailable() {
        BusinessContextSnapshot snapshot = createSnapshot(10L, "Shree Ganesh Kirana");
        when(tenantContext.getCurrentBusinessId()).thenReturn(10L);
        when(tenantContext.getCurrentUserId()).thenReturn(99L);
        when(contextProvider.getSnapshotForBusiness(10L)).thenReturn(snapshot);
        when(ollamaAiProvider.isAvailable()).thenReturn(false);
        when(interactionRepository.save(any(AiInteraction.class))).thenAnswer(inv -> inv.getArgument(0));

        AiChatResponse response = aiAssistantService.askQuestion(new AiChatRequest("What is my net operating profit?"));

        assertEquals("PROFIT_AND_EXPENSES", response.intent());
        assertEquals("LIVE_DB", response.dataMode());
        assertEquals("DETERMINISTIC_FALLBACK", response.providerUsed());
        assertFalse(response.llmEnhanced());
        assertEquals(new BigDecimal("49300.00"), response.verifiedMetrics().get("netOperatingProfit"));
        assertTrue(response.answer().contains("49300.00"));
    }

    @Test
    void fallsBackGracefullyWhenOllamaThrowsDuringInference() {
        BusinessContextSnapshot snapshot = createSnapshot(10L, "Shree Ganesh Kirana");
        when(tenantContext.getCurrentBusinessId()).thenReturn(10L);
        when(tenantContext.getCurrentUserId()).thenReturn(99L);
        when(contextProvider.getSnapshotForBusiness(10L)).thenReturn(snapshot);
        when(ollamaAiProvider.isAvailable()).thenReturn(true);
        when(ollamaAiProvider.generate(any(AiProvider.GenerationRequest.class)))
                .thenThrow(new IllegalStateException("timeout"));
        when(interactionRepository.save(any(AiInteraction.class))).thenAnswer(inv -> inv.getArgument(0));

        AiChatResponse response = aiAssistantService.askQuestion(new AiChatRequest("Which products need restocking?"));

        assertEquals("INVENTORY_AND_LOW_STOCK", response.intent());
        assertEquals("DETERMINISTIC_FALLBACK", response.providerUsed());
        assertFalse(response.llmEnhanced());
    }

    private BusinessContextSnapshot createSnapshot(Long businessId, String name) {
        return new BusinessContextSnapshot(
                businessId, name, "GROCERY", "INR", 15,
                "LIVE_DB", BusinessDataContextProvider.LIVE_NOTICE,
                new BigDecimal("18450.00"), new BigDecimal("428000.00"),
                new BigDecimal("12000.00"), new BigDecimal("4000.00"),
                new BigDecimal("378000.00"), new BigDecimal("176000.00"),
                new BigDecimal("182000.00"), new BigDecimal("54000.00"),
                new BigDecimal("318500.00"), new BigDecimal("44200.00"),
                new BigDecimal("612400.00"), 48,
                List.of(), List.of(),
                List.of(new BusinessContextSnapshot.LowStockItem("SKU-104", "Mustard Oil 1L", new BigDecimal("6"), new BigDecimal("25"), "Bottles", new BigDecimal("40"))),
                List.of(), List.of(), List.of()
        );
    }
}
