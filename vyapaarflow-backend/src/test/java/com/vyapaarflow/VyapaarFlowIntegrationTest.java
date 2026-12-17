package com.vyapaarflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.dto.LoginRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.entity.User;
import com.vyapaarflow.notification.SignedQrService;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import com.vyapaarflow.repository.UserRepository;
import com.vyapaarflow.service.PasswordResetService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full-stack integration test verifying Flyway V1-V4, MySQL persistence in vyapaarflow_test_db,
 * BCrypt + JWT auth, strict tenant isolation, full ERP workflows, real AI data integration,
 * and controlled agent execution with automatic transaction rollback.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class VyapaarFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetService passwordResetService;

    @Autowired
    private BusinessSettingsRepository businessSettingsRepository;

    @DynamicPropertySource
    static void configureTestJwtSecret(DynamicPropertyRegistry registry) {
        String ephemeralTestSecret = UUID.randomUUID() + "-" + UUID.randomUUID();
        registry.add("app.security.jwt.secret", () -> ephemeralTestSecret);
    }

    @Test
    void fullErpWorkflowEnforcesTenantIsolationFinancialAccuracyAndRealAiData() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "owner.a." + suffix + "@vyapaarflow.test";
        String emailB = "owner.b." + suffix + "@vyapaarflow.test";

        // 1. Protected routes reject unauthenticated access
        mockMvc.perform(get("/api/business/profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/ai/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/agents")).andExpect(status().isUnauthorized());

        // 2. Register Business A & Business B
        String tokenA = registerAndExtractToken("Alpha Kirana " + suffix, emailA, "StrongPass#123");
        String tokenB = registerAndExtractToken("Beta Electronics " + suffix, emailB, "StrongPass#456");

        // Login check
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(emailA, "WrongPass"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(emailA, "StrongPass#123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("OWNER"));

        // 3. Create Category & Product (Opening stock 10 @ 100.00 cost, 150.00 sell, min 5)
        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Grains\",\"description\":\"Staples\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long categoryId = readId(catRes);

        MvcResult prodRes = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "categoryId": %d,
                                  "sku": "RICE-25",
                                  "name": "Basmati Rice 25kg",
                                  "unit": "BAG",
                                  "purchasePrice": 100.00,
                                  "sellingPrice": 150.00,
                                  "openingStock": 10,
                                  "minStockLevel": 5
                                }
                                """.formatted(categoryId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentStock").value(10.0))
                .andReturn();
        long productId = readId(prodRes);

        // 4. Create Supplier & Purchase (+10 units @ 120.00 => weighted avg cost = 110.00, stock = 20)
        MvcResult suppRes = mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"AgroMills\",\"phone\":\"9876500001\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long supplierId = readId(suppRes);

        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "supplierId": %d,
                                  "paidAmount": 0,
                                  "items": [{"productId": %d, "quantity": 10, "unitCost": 120.00}]
                                }
                                """.formatted(supplierId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(1200.00))
                .andExpect(jsonPath("$.data.paymentStatus").value("UNPAID"));

        mockMvc.perform(get("/api/products/" + productId).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentStock").value(20.0))
                .andExpect(jsonPath("$.data.purchasePrice").value(110.00));

        // 5. Create Customer & Credit Sale (16 units @ 150 = 2400, COGS = 16 * 110 = 1760, stock -> 4 <= min 5)
        MvcResult custRes = mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sharma Mart\",\"phone\":\"9876500002\",\"reminderOptOut\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        long customerId = readId(custRes);

        MvcResult saleRes = mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": %d,
                                  "paymentMethod": "CREDIT",
                                  "items": [{"productId": %d, "quantity": 16}]
                                }
                                """.formatted(customerId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(2400.00))
                .andExpect(jsonPath("$.data.paymentStatus").value("CREDIT"))
                .andReturn();
        long saleId = readId(saleRes);

        // Insufficient stock check (only 4 left, try selling 10)
        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethod": "CASH",
                                  "items": [{"productId": %d, "quantity": 10}]
                                }
                                """.formatted(productId)))
                .andExpect(status().isBadRequest());

        // 6. Partial Customer Payment (1000.00 via UPI) + duplicate idempotency check
        String payPayload = """
                {
                  "partyType": "CUSTOMER",
                  "partyId": %d,
                  "invoiceId": %d,
                  "idempotencyKey": "pay-cust-%s",
                  "amount": 1000.00,
                  "paymentMethod": "UPI",
                  "referenceNumber": "UTR123"
                }
                """.formatted(customerId, saleId, suffix);

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payPayload))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payPayload))
                .andExpect(status().isConflict());

        // Supplier partial payment (500.00)
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "partyType": "SUPPLIER",
                                  "partyId": %d,
                                  "amount": 500.00,
                                  "paymentMethod": "BANK_TRANSFER"
                                }
                                """.formatted(supplierId)))
                .andExpect(status().isCreated());

        // Expense (300.00)
        mockMvc.perform(post("/api/expenses")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"Electricity\",\"amount\":300.00,\"paymentMethod\":\"CASH\",\"description\":\"Shop bill\"}"))
                .andExpect(status().isCreated());

        // 7. Verify Real Financial Dashboard & AI Chat against Live DB
        mockMvc.perform(get("/api/analytics/dashboard").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataMode").value("LIVE_DB"))
                .andExpect(jsonPath("$.data.monthlyNetSales").value(2400.00))
                .andExpect(jsonPath("$.data.costOfGoodsSold").value(1760.00))
                .andExpect(jsonPath("$.data.grossProfit").value(640.00))
                .andExpect(jsonPath("$.data.operatingExpenses").value(300.00))
                .andExpect(jsonPath("$.data.netOperatingProfit").value(340.00))
                .andExpect(jsonPath("$.data.customerOutstanding").value(1400.00))
                .andExpect(jsonPath("$.data.supplierOutstanding").value(700.00))
                .andExpect(jsonPath("$.data.lowStockCount").value(1));

        mockMvc.perform(post("/api/ai/chat")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What is my actual net operating profit?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataMode").value("LIVE_DB"))
                .andExpect(jsonPath("$.data.verifiedMetrics.netSales").value(2400.00))
                .andExpect(jsonPath("$.data.verifiedMetrics.costOfGoodsSold").value(1760.00))
                .andExpect(jsonPath("$.data.verifiedMetrics.netOperatingProfit").value(340.00));

        // 8. Tenant isolation: Business B sees zero products/sales/history and gets 404 on Business A IDs
        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/products/" + productId).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/sales/" + saleId).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/ai/history").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        // 9. Controlled Agent on real data + duplicate prevention + owner approval + tenant isolation
        MvcResult runRes = mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/run")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.data.duplicatePrevented").value(false))
                .andReturn();
        long taskId = readId(runRes);

        mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/run")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(taskId))
                .andExpect(jsonPath("$.data.duplicatePrevented").value(true));

        mockMvc.perform(post("/api/agents/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/agents/tasks/" + taskId + "/approve")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
    }

    @Test
    void salesAutoPricingEnforcesServerSellingPriceTaxAndHistoricalSnapshots() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String token = registerAndExtractToken("AutoPrice Store " + suffix, "autoprice." + suffix + "@vyapaarflow.test", "StrongPass#789");

        // Create two products with distinct purchasePrice and sellingPrice
        MvcResult prod1Res = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "AP-1-%s",
                                  "name": "Premium Tea",
                                  "unit": "KG",
                                  "purchasePrice": 80.00,
                                  "sellingPrice": 120.50,
                                  "openingStock": 15.000,
                                  "minStockLevel": 2.000
                                }
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long prod1Id = readId(prod1Res);

        MvcResult prod2Res = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "AP-2-%s",
                                  "name": "Filter Coffee",
                                  "unit": "PCS",
                                  "purchasePrice": 30.00,
                                  "sellingPrice": 45.10,
                                  "openingStock": 20.000,
                                  "minStockLevel": 3.000
                                }
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long prod2Id = readId(prod2Res);

        // Product detail lookup returns saved sellingPrice (not purchasePrice)
        mockMvc.perform(get("/api/products/" + prod1Id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sellingPrice").value(120.50))
                .andExpect(jsonPath("$.data.purchasePrice").value(80.00));

        // 1. Multi-item sale with decimal quantity, discount, tax disabled, and tampered client unitPrice/taxAmount
        // 2.500 * 120.50 = 301.25; 3 * 45.10 = 135.30; subtotal = 436.55; discount = 36.55 -> total = 400.00
        MvcResult saleNoTaxRes = mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethod": "CASH",
                                  "discountAmount": 36.55,
                                  "taxAmount": 50.00,
                                  "items": [
                                    {"productId": %d, "quantity": 2.500, "unitPrice": 1.00},
                                    {"productId": %d, "quantity": 3, "unitPrice": 2.00}
                                  ]
                                }
                                """.formatted(prod1Id, prod2Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.subtotal").value(436.55))
                .andExpect(jsonPath("$.data.discountAmount").value(36.55))
                .andExpect(jsonPath("$.data.taxAmount").value(0.00))
                .andExpect(jsonPath("$.data.totalAmount").value(400.00))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(120.50))
                .andExpect(jsonPath("$.data.items[0].lineTotal").value(301.25))
                .andExpect(jsonPath("$.data.items[1].unitPrice").value(45.10))
                .andExpect(jsonPath("$.data.items[1].lineTotal").value(135.30))
                .andReturn();
        long historicalSaleId = readId(saleNoTaxRes);

        // 2. Enable 18% GST tax in Business Settings and verify backend applies authoritative tax
        mockMvc.perform(put("/api/business/settings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currencyCode": "INR",
                                  "defaultCreditDays": 15,
                                  "taxEnabled": true,
                                  "defaultTaxRate": 18.00,
                                  "reminderEnabled": true,
                                  "allowNegativeStock": false
                                }
                                """))
                .andExpect(status().isOk());

        // 1.500 * 120.50 = 180.75; discount = 10.75 -> taxable = 170.00; 18% tax = 30.60 -> total = 200.60
        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethod": "UPI",
                                  "discountAmount": 10.75,
                                  "taxAmount": 0.00,
                                  "items": [
                                    {"productId": %d, "quantity": 1.500}
                                  ]
                                }
                                """.formatted(prod1Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.subtotal").value(180.75))
                .andExpect(jsonPath("$.data.discountAmount").value(10.75))
                .andExpect(jsonPath("$.data.taxAmount").value(30.60))
                .andExpect(jsonPath("$.data.totalAmount").value(200.60));

        // 3. Reject invalid numeric inputs & insufficient stock (remaining prod1 stock = 15 - 2.5 - 1.5 = 11.000)
        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethod": "CASH",
                                  "items": [{"productId": %d, "quantity": 12.000}]
                                }
                                """.formatted(prod1Id)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethod": "CASH",
                                  "items": [{"productId": %d, "quantity": -1}]
                                }
                                """.formatted(prod1Id)))
                .andExpect(status().isBadRequest());

        // 4. Update product sellingPrice later -> historical invoice must keep original 120.50 price snapshot
        mockMvc.perform(put("/api/products/" + prod1Id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "AP-1-%s",
                                  "name": "Premium Tea",
                                  "unit": "KG",
                                  "purchasePrice": 95.00,
                                  "sellingPrice": 199.00,
                                  "minStockLevel": 2.000
                                }
                                """.formatted(suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sellingPrice").value(199.00));

        mockMvc.perform(get("/api/sales/" + historicalSaleId + "/invoice")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sale.totalAmount").value(400.00))
                .andExpect(jsonPath("$.data.sale.items[0].unitPrice").value(120.50))
                .andExpect(jsonPath("$.data.sale.items[0].lineTotal").value(301.25));
    }

    @Test
    void businessGraphsOwnerQrRemindersSevenAgentsAndForgotPasswordWorkEndToEnd() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "full.a." + suffix + "@vyapaarflow.test";
        String emailB = "full.b." + suffix + "@vyapaarflow.test";
        String tokenA = registerAndExtractToken("Full Shop A " + suffix, emailA, "PassWord#123");
        String tokenB = registerAndExtractToken("Full Shop B " + suffix, emailB, "PassWord#456");

        // 1. Seed product, customer, credit sale, and expense for Shop A
        MvcResult prodRes = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "GR-1-%s",
                                  "name": "Ghee 1L",
                                  "unit": "BTL",
                                  "purchasePrice": 400.00,
                                  "sellingPrice": 550.00,
                                  "openingStock": 5.000,
                                  "minStockLevel": 3.000
                                }
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long prodId = readId(prodRes);

        MvcResult custRes = mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Patel Kirana\",\"phone\":\"9876511111\",\"reminderOptOut\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        long custId = readId(custRes);

        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": %d,
                                  "paymentMethod": "CREDIT",
                                  "items": [{"productId": %d, "quantity": 3}]
                                }
                                """.formatted(custId, prodId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(1650.00));

        mockMvc.perform(post("/api/expenses")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"Rent\",\"amount\":500.00,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated());

        // 2. Business Analysis Graphs & GenAI chart endpoint (with Shop B isolation & empty dataset check)
        mockMvc.perform(get("/api/analytics/graphs?range=30d").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summaryKpis.netSales").value(1650.00))
                .andExpect(jsonPath("$.data.summaryKpis.customerOutstanding").value(1650.00))
                .andExpect(jsonPath("$.data.charts", hasSize(6)));

        mockMvc.perform(get("/api/analytics/graphs?range=12m").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summaryKpis.netSales").value(0.00))
                .andExpect(jsonPath("$.data.charts[0].series", hasSize(0)));

        mockMvc.perform(post("/api/analytics/ai-chart")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Show customer receivables ageing\",\"range\":\"30d\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selectedChartKey").value("receivablesAgeing"))
                .andExpect(jsonPath("$.data.fallbackUsed").value(true));

        // 3. Owner Payment QR Upload, Metadata, Preview, Isolation, Replace & Remove
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00};
        MockMultipartFile qrPng = new MockMultipartFile("file", "qr.png", "image/png", validPng);
        MockMultipartFile invalidFile = new MockMultipartFile("file", "bad.txt", "text/plain", "not-an-image".getBytes());

        mockMvc.perform(multipart("/api/business/payment-qr").file(invalidFile)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/business/payment-qr").file(qrPng)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(true))
                .andExpect(jsonPath("$.data.mimeType").value("image/png"));

        mockMvc.perform(put("/api/business/payment-qr/meta")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"upiId\":\"shopA@upi\",\"paymentDisplayName\":\"Full Shop A\",\"paymentInstructions\":\"Pay via UPI\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.upiId").value("shopA@upi"));

        // Shop B must NOT see Shop A's QR
        mockMvc.perform(get("/api/business/payment-qr").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false));

        // 4. All 7 Agents + QR-enabled Customer Reminder workflow
        mockMvc.perform(get("/api/agents").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(7)));

        for (String agent : new String[]{
                "LOW_STOCK_MONITOR", "SALES_ANALYSIS", "CUSTOMER_INSIGHTS",
                "EXPENSE_MONITOR", "SUPPLIER_PAYMENT", "DAILY_BUSINESS_SUMMARY"}) {
            mockMvc.perform(post("/api/agents/" + agent + "/run").header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        }

        MvcResult remTaskRes = mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/run")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andReturn();
        long remTaskId = readId(remTaskRes);

        MvcResult remListRes = mockMvc.perform(get("/api/reminders").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrConfigured").value(true))
                .andExpect(jsonPath("$.data.externalProviderConfigured").value(false))
                .andExpect(jsonPath("$.data.reminders", hasSize(1)))
                .andExpect(jsonPath("$.data.reminders[0].qrIncluded").value(true))
                .andExpect(jsonPath("$.data.reminders[0].status").value("PENDING_APPROVAL"))
                .andReturn();
        long reminderId = objectMapper.readTree(remListRes.getResponse().getContentAsString())
                .path("data").path("reminders").get(0).path("id").asLong();

        // Approve task -> approves linked reminder (NOT marked SENT!) -> mark manually shared
        mockMvc.perform(post("/api/agents/tasks/" + remTaskId + "/approve")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(post("/api/reminders/" + reminderId + "/mark-shared")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MANUAL_SHARED"));

        // Remove QR check
        mockMvc.perform(delete("/api/business/payment-qr").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false));

        // 5. Forgot Password non-enumeration + token single-use + JWT revocation + login with new password
        MvcResult fpMissing = mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody." + suffix + "@vyapaarflow.test\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult fpReal = mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + emailA + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(
                objectMapper.readTree(fpMissing.getResponse().getContentAsString()).path("message").asText(),
                objectMapper.readTree(fpReal.getResponse().getContentAsString()).path("message").asText());

        User userA = userRepository.findByEmailIgnoreCase(emailA).orElseThrow();
        String rawResetToken = ReflectionTestUtils.invokeMethod(
                passwordResetService, "issueTokenForTest", userA, Duration.ofMinutes(15));

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "%s",
                                  "newPassword": "NewStrongPass#999",
                                  "confirmPassword": "NewStrongPass#999"
                                }
                                """.formatted(rawResetToken)))
                .andExpect(status().isOk());

        // Old JWT revoked after password reset
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isUnauthorized());

        // Reusing reset token must fail
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "%s",
                                  "newPassword": "AnotherPass#999",
                                  "confirmPassword": "AnotherPass#999"
                                }
                                """.formatted(rawResetToken)))
                .andExpect(status().isBadRequest());

        // Old password fails, new password succeeds
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(emailA, "PassWord#123"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(emailA, "NewStrongPass#999"))))
                .andExpect(status().isOk());
    }

    @Test
    void notificationChannelsSignedQrAndReminderControlsWorkEndToEnd() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "notif.a." + suffix + "@vyapaarflow.test";
        String emailB = "notif.b." + suffix + "@vyapaarflow.test";
        String tokenA = registerAndExtractToken("Notify Shop A " + suffix, emailA, "PassWord#123");
        String tokenB = registerAndExtractToken("Notify Shop B " + suffix, emailB, "PassWord#456");

        User ownerA = userRepository.findByEmailIgnoreCase(emailA).orElseThrow();
        long bizAId = ownerA.getBusinessId();
        User ownerB = userRepository.findByEmailIgnoreCase(emailB).orElseThrow();
        long bizBId = ownerB.getBusinessId();

        // 1. Honest channel configuration status (no live WhatsApp/SMS/SMTP credentials in test profile)
        mockMvc.perform(get("/api/reminders/channels").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrConfigured").value(false))
                .andExpect(jsonPath("$.data.channels", hasSize(4)))
                .andExpect(jsonPath("$.data.channels[0].channel").value("WHATSAPP"))
                .andExpect(jsonPath("$.data.channels[0].configured").value(false))
                .andExpect(jsonPath("$.data.channels[0].statusLabel").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.data.channels[1].channel").value("SMS"))
                .andExpect(jsonPath("$.data.channels[1].configured").value(false))
                .andExpect(jsonPath("$.data.channels[2].channel").value("EMAIL"))
                .andExpect(jsonPath("$.data.channels[2].configured").value(false))
                .andExpect(jsonPath("$.data.channels[3].channel").value("MANUAL_SHARE"))
                .andExpect(jsonPath("$.data.channels[3].configured").value(true));

        // 2. Upload QR for Shop A, generate signed public QR link & verify cross-tenant protection
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00};
        MockMultipartFile qrPng = new MockMultipartFile("file", "qr.png", "image/png", validPng);
        mockMvc.perform(multipart("/api/business/payment-qr").file(qrPng)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(true));

        // Ensure Shop B still cannot retrieve Shop A's QR via authenticated or public routes
        mockMvc.perform(get("/api/business/payment-qr").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false));

        BusinessSettings settingsA = businessSettingsRepository.findByBusinessId(bizAId).orElseThrow();
        SignedQrService localSignedQr = new SignedQrService(
                "integration-public-qr-secret-check",
                "http://localhost:8080",
                businessSettingsRepository);
        String signedUrl = localSignedQr.buildSignedQrUrlIfPublic(settingsA).orElseThrow();
        assertTrue(signedUrl.contains("/api/public/qr/" + bizAId));

        // Bad/missing signature rejected even on unauthenticated public QR endpoint
        mockMvc.perform(get("/api/public/qr/" + bizAId + "?exp=9999999999&sig=invalid"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/public/qr/" + bizBId + "?exp=9999999999&sig=invalid"))
                .andExpect(status().isNotFound());

        // 3. Seed customer credit sale -> run OVERDUE_RECEIVABLE_DETECTOR -> pause/resume -> guards -> dismiss
        MvcResult prodRes = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "NR-1-%s",
                                  "name": "Sugar 5kg",
                                  "unit": "BAG",
                                  "purchasePrice": 180.00,
                                  "sellingPrice": 225.00,
                                  "openingStock": 10.000,
                                  "minStockLevel": 2.000
                                }
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andReturn();
        long prodId = readId(prodRes);

        MvcResult custRes = mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Verma Mart\",\"phone\":\"9876543219\",\"email\":\"verma@example.com\",\"reminderOptOut\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        long custId = readId(custRes);

        mockMvc.perform(post("/api/sales")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": %d,
                                  "paymentMethod": "CREDIT",
                                  "items": [{"productId": %d, "quantity": 2}]
                                }
                                """.formatted(custId, prodId)))
                .andExpect(status().isCreated());

        // Agent pause/resume workflow
        mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/pause")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));
        mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/resume")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));

        mockMvc.perform(post("/api/agents/OVERDUE_RECEIVABLE_DETECTOR/run")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));

        MvcResult remListRes = mockMvc.perform(get("/api/reminders").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reminders", hasSize(1)))
                .andReturn();
        long reminderId = objectMapper.readTree(remListRes.getResponse().getContentAsString())
                .path("data").path("reminders").get(0).path("id").asLong();

        // Shop B cannot approve or send Shop A's reminder
        mockMvc.perform(post("/api/reminders/" + reminderId + "/approve")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // Sending before owner approval returns 409 Conflict
        mockMvc.perform(post("/api/reminders/" + reminderId + "/send")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"WHATSAPP\"}"))
                .andExpect(status().isConflict());

        // Approve reminder then attempt unconfigured WhatsApp -> 400 Bad Request, status stays APPROVED (never SENT)
        mockMvc.perform(post("/api/reminders/" + reminderId + "/approve")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(post("/api/reminders/" + reminderId + "/send")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"WHATSAPP\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/reminders").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reminders[0].status").value("APPROVED"));

        // Dismiss reminder cleanly
        mockMvc.perform(post("/api/reminders/" + reminderId + "/dismiss")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISMISSED"));
    }

    private long readId(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private String registerAndExtractToken(String businessName, String email, String password) throws Exception {
        RegisterBusinessRequest req = new RegisterBusinessRequest(
                businessName, "GROCERY", "9876543210", "Owner", email, password, "Hyderabad"
        );
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asText();
        assertFalse(token.isBlank());
        return token;
    }
}
