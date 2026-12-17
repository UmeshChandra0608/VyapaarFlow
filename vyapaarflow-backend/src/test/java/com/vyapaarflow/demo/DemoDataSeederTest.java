package com.vyapaarflow.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.demo.DemoDataSeeder.DemoSeedSummary;
import com.vyapaarflow.dto.LoginRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
import com.vyapaarflow.entity.*;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Verifies DemoDataSeeder against vyapaarflow_test_db only:
 * idempotency on double execution, ledger/stock reconciliation, historical snapshots,
 * all 6 graphs, all 7 agents, AI Q&A, reminder manual-share safety, and strict tenant isolation.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class DemoDataSeederTest {

    @Autowired private DemoDataSeeder demoDataSeeder;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private SaleRepository saleRepository;
    @Autowired private SaleItemRepository saleItemRepository;
    @Autowired private PurchaseRepository purchaseRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CustomerLedgerRepository customerLedgerRepository;
    @Autowired private SupplierLedgerRepository supplierLedgerRepository;
    @Autowired private CustomerReminderRepository reminderRepository;
    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private BusinessRepository businessRepository;

    @DynamicPropertySource
    static void configureJwtSecret(DynamicPropertyRegistry registry) {
        String ephemeral = UUID.randomUUID() + "-" + UUID.randomUUID();
        registry.add("app.security.jwt.secret", () -> ephemeral);
    }

    @Test
    void seedsIdempotentlyReconcilesFinancialsAndPowersGraphsAgentsAiAndIsolation() throws Exception {
        String demoPassword = "DemoTest#" + UUID.randomUUID().toString().substring(0, 8);

        // 1. First seed run populates full demo mart
        DemoSeedSummary first = demoDataSeeder.seedDemoBusiness(demoPassword);
        assertFalse(first.skippedAlreadySeeded());
        Long demoBizId = first.businessId();
        assertNotNull(demoBizId);
        assertEquals(6, first.categoriesCreated());
        assertEquals(23, first.productsCreated());
        assertEquals(6, first.suppliersCreated());
        assertEquals(11, first.customersCreated());
        assertEquals(18, first.purchasesCreated());
        assertEquals(40, first.salesCreated());
        assertEquals(6, first.paymentsCreated());
        assertEquals(20, first.expensesCreated());
        assertEquals(7, first.agentsExecuted());
        assertEquals(6, first.remindersCreated());

        // 2. Second seed run MUST be strictly idempotent (zero duplicate entities & never modify existing password)
        User seededOwnerBeforeRepeat = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_OWNER_EMAIL).orElseThrow();
        String originalHash = seededOwnerBeforeRepeat.getPasswordHash();
        int originalTokenVersion = seededOwnerBeforeRepeat.getTokenVersion();

        DemoSeedSummary second = demoDataSeeder.seedDemoBusiness("DifferentAttemptedPass#999");
        assertTrue(second.skippedAlreadySeeded());
        assertEquals(demoBizId, second.businessId());
        User seededOwnerAfterRepeat = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_OWNER_EMAIL).orElseThrow();
        assertEquals(originalHash, seededOwnerAfterRepeat.getPasswordHash());
        assertEquals(originalTokenVersion, seededOwnerAfterRepeat.getTokenVersion());
        assertEquals(23, productRepository.findAllByBusinessIdOrderByNameAsc(demoBizId).size());
        assertEquals(11, customerRepository.findAllByBusinessIdOrderByNameAsc(demoBizId).size());
        assertEquals(40, saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(demoBizId).size());
        assertEquals(18, purchaseRepository.findAllByBusinessIdOrderByPurchaseDateDescIdDesc(demoBizId).size());

        // 3. Reconcile customer & supplier ledgers against invoices and open balances
        List<Customer> customers = customerRepository.findAllByBusinessIdOrderByNameAsc(demoBizId);
        for (Customer c : customers) {
            List<CustomerLedger> entries = customerLedgerRepository
                    .findAllByBusinessIdAndCustomerIdOrderByCreatedAtDescIdDesc(demoBizId, c.getId());
            BigDecimal debitSum = entries.stream().map(CustomerLedger::getDebitAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal creditSum = entries.stream().map(CustomerLedger::getCreditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, c.getOutstandingBalance().compareTo(debitSum.subtract(creditSum)),
                    "Customer ledger mismatch for " + c.getName());
        }

        List<Supplier> suppliers = supplierRepository.findAllByBusinessIdOrderByNameAsc(demoBizId);
        for (Supplier s : suppliers) {
            List<SupplierLedger> entries = supplierLedgerRepository
                    .findAllByBusinessIdAndSupplierIdOrderByCreatedAtDescIdDesc(demoBizId, s.getId());
            BigDecimal creditSum = entries.stream().map(SupplierLedger::getCreditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal debitSum = entries.stream().map(SupplierLedger::getDebitAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, s.getOutstandingBalance().compareTo(creditSum.subtract(debitSum)),
                    "Supplier ledger mismatch for " + s.getName());
        }

        // 4. Historical invoice snapshot keeps 320.00 while current Demo Rice 5kg is 350.00
        Product rice = productRepository.findAllByBusinessIdOrderByNameAsc(demoBizId).stream()
                .filter(p -> "DEM-GRC-001".equals(p.getSku()))
                .findFirst().orElseThrow();
        assertEquals(0, rice.getSellingPrice().compareTo(new BigDecimal("350.00")));
        Sale historicalInv = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(demoBizId).stream()
                .filter(s -> "DEMO-INV-01".equals(s.getInvoiceNumber()))
                .findFirst().orElseThrow();
        SaleItem historicalRiceLine = saleItemRepository.findAllByBusinessIdAndSaleId(demoBizId, historicalInv.getId()).stream()
                .filter(it -> rice.getId().equals(it.getProductId()))
                .findFirst().orElseThrow();
        assertEquals(0, historicalRiceLine.getUnitPrice().compareTo(new BigDecimal("320.00")));

        // 5. Log in via real HTTP /api/auth/login
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(DemoDataSeeder.DEMO_OWNER_EMAIL, demoPassword))))
                .andExpect(status().isOk())
                .andReturn();
        String demoToken = objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("token").asText();

        // 6. Verify Dashboard KPIs show positive profit & real live values
        mockMvc.perform(get("/api/analytics/dashboard").header("Authorization", "Bearer " + demoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataMode").value("LIVE_DB"))
                .andExpect(jsonPath("$.data.todaySales").value(greaterThan(0.0)))
                .andExpect(jsonPath("$.data.monthlyNetSales").value(greaterThan(0.0)))
                .andExpect(jsonPath("$.data.netOperatingProfit").value(greaterThan(0.0)))
                .andExpect(jsonPath("$.data.lowStockCount").value(greaterThan(2)));

        // 7. Verify all 6 analytics graphs populate real non-empty series across ranges
        for (String range : new String[]{"30d", "90d", "12m", "all"}) {
            MvcResult graphRes = mockMvc.perform(get("/api/analytics/graphs?range=" + range)
                            .header("Authorization", "Bearer " + demoToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.charts", hasSize(6)))
                    .andReturn();
            JsonNode charts = objectMapper.readTree(graphRes.getResponse().getContentAsString())
                    .path("data").path("charts");
            for (JsonNode chart : charts) {
                assertFalse(chart.path("series").isEmpty(), "Expected non-empty series for " + chart.path("chartKey").asText() + " in range " + range);
            }
        }

        // Verify receivables ageing spans all 4 buckets (0-30, 31-60, 61-90, 90+)
        MvcResult g12m = mockMvc.perform(get("/api/analytics/graphs?range=12m")
                        .header("Authorization", "Bearer " + demoToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode ageingValues = objectMapper.readTree(g12m.getResponse().getContentAsString())
                .path("data").path("charts").get(3).path("series").get(0).path("values");
        assertEquals(4, ageingValues.size());
        for (JsonNode v : ageingValues) {
            assertTrue(v.asDouble() > 0.0, "Every ageing bucket should contain real overdue demo balances");
        }

        // 8. Reminders include demo QR, keep PENDING_APPROVAL/APPROVED/MANUAL_SHARED only (never false SENT)
        List<CustomerReminder> remEntities = reminderRepository.findTop50ByBusinessIdOrderByCreatedAtDescIdDesc(demoBizId);
        assertEquals(6, remEntities.size());
        assertTrue(remEntities.stream().allMatch(CustomerReminder::isQrIncluded));
        assertTrue(remEntities.stream().noneMatch(r -> "SENT".equals(r.getStatus()) || "DELIVERED".equals(r.getStatus())));

        mockMvc.perform(get("/api/reminders/channels").header("Authorization", "Bearer " + demoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrConfigured").value(true))
                .andExpect(jsonPath("$.data.channels[0].statusLabel").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.data.channels[3].statusLabel").value("AVAILABLE"));

        // 9. AI assistant answers realistic demo questions with verified LIVE_DB metrics
        for (String q : new String[]{
                "How much did my business sell this month?",
                "What is my net operating profit?",
                "Which products are running low?",
                "Who has overdue payments?",
                "How much do I owe suppliers?"
        }) {
            mockMvc.perform(post("/api/ai/chat")
                            .header("Authorization", "Bearer " + demoToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("question", q))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.dataMode").value("LIVE_DB"))
                    .andExpect(jsonPath("$.data.verifiedMetrics.businessName").value(DemoDataSeeder.DEMO_BUSINESS_NAME));
        }

        // 10. Strict tenant isolation: a separate real tenant sees 0 demo products/customers/sales
        String otherEmail = "isolated." + UUID.randomUUID().toString().substring(0, 8) + "@vyapaarflow.test";
        MvcResult regOther = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterBusinessRequest(
                                "Separate Fresh Shop", "GROCERY", "9876543000", "Other Owner", otherEmail, "OtherPass#123", "Warangal"))))
                .andExpect(status().isCreated())
                .andReturn();
        String otherToken = objectMapper.readTree(regOther.getResponse().getContentAsString())
                .path("data").path("token").asText();

        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/reminders").header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reminders", hasSize(0)));
    }

    @Test
    void rejectsSeedingWhenDemoEmailBelongsToUnverifiedBusinessWithoutMarkerInvoice() {
        String existingPass = "RealOwnerPass#123";
        authService.register(new RegisterBusinessRequest(
                "Existing Unverified Store",
                "RETAIL",
                "9876543210",
                "Real Store Owner",
                DemoDataSeeder.DEMO_OWNER_EMAIL,
                existingPass,
                "MG Road, Hyderabad"
        ));

        User existingOwner = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_OWNER_EMAIL).orElseThrow();
        Long existingBizId = existingOwner.getBusinessId();
        String originalPasswordHash = existingOwner.getPasswordHash();
        int originalTokenVersion = existingOwner.getTokenVersion();

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> demoDataSeeder.seedDemoBusiness("OverwrittenDemoPass#999"));
        assertTrue(ex.getMessage().contains(DemoDataSeeder.DEMO_SEED_MARKER_INVOICE));

        User ownerAfter = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_OWNER_EMAIL).orElseThrow();
        assertEquals(originalPasswordHash, ownerAfter.getPasswordHash());
        assertEquals(originalTokenVersion, ownerAfter.getTokenVersion());

        Business bizAfter = businessRepository.findById(existingBizId).orElseThrow();
        assertEquals("Existing Unverified Store", bizAfter.getBusinessName());
        assertNull(bizAfter.getGstNumber());

        assertTrue(productRepository.findAllByBusinessIdOrderByNameAsc(existingBizId).isEmpty());
        assertTrue(customerRepository.findAllByBusinessIdOrderByNameAsc(existingBizId).isEmpty());
        assertTrue(supplierRepository.findAllByBusinessIdOrderByNameAsc(existingBizId).isEmpty());
        assertTrue(purchaseRepository.findAllByBusinessIdOrderByPurchaseDateDescIdDesc(existingBizId).isEmpty());
        assertTrue(saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(existingBizId).isEmpty());
    }
}
