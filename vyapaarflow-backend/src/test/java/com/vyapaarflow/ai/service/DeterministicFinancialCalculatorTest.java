package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeterministicFinancialCalculatorTest {

    private final DeterministicFinancialCalculator calculator = new DeterministicFinancialCalculator();

    private BusinessContextSnapshot sampleSnapshot() {
        return new BusinessContextSnapshot(
                1L,
                "Test Mart",
                "GROCERY",
                "INR",
                15,
                "DEMO_SAMPLE",
                "Demo",
                new BigDecimal("10000.00"),
                new BigDecimal("428000.00"),
                new BigDecimal("12000.00"),
                new BigDecimal("4000.00"),
                new BigDecimal("378000.00"),
                new BigDecimal("176000.00"),
                new BigDecimal("182000.00"),
                new BigDecimal("54000.00"),
                new BigDecimal("318500.00"),
                new BigDecimal("44200.00"),
                new BigDecimal("600000.00"),
                48,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new BusinessContextSnapshot.OverdueCustomerItem("C1", "9800000001", new BigDecimal("14500.00"), 19, false),
                        new BusinessContextSnapshot.OverdueCustomerItem("C2", "9800000002", new BigDecimal("9200.00"), 11, false)
                ),
                List.of(
                        new BusinessContextSnapshot.SupplierDueItem("S1", new BigDecimal("42000.00"), 3)
                )
        );
    }

    @Test
    void computesNetSalesGrossProfitOperatingProfitAndMarginAccurately() {
        BusinessContextSnapshot s = sampleSnapshot();

        assertEquals(new BigDecimal("412000.00"), calculator.calculateNetSales(s));
        assertEquals(new BigDecimal("93500.00"), calculator.calculateGrossProfit(s));
        assertEquals(new BigDecimal("49300.00"), calculator.calculateNetOperatingProfit(s));
        assertEquals(new BigDecimal("11.97"), calculator.calculateProfitMarginPercent(s));
        assertEquals(new BigDecimal("8.99"), calculator.calculateMomGrowthPercent(s));
        assertEquals(new BigDecimal("23700.00"), calculator.calculateTotalCustomerOutstanding(s));
        assertEquals(new BigDecimal("42000.00"), calculator.calculateTotalSupplierOutstanding(s));
    }
}
