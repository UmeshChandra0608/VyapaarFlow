package com.vyapaarflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.dto.LoginRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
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
