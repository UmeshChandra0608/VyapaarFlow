package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.dto.BusinessContextSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Performs all VyapaarFlow financial calculations deterministically in Java.
 * LLMs are never permitted to compute or alter financial numbers.
 */
@Component
public class DeterministicFinancialCalculator {

    public BigDecimal calculateNetSales(BusinessContextSnapshot s) {
        return s.monthGrossSales()
                .subtract(s.monthDiscounts())
                .subtract(s.monthSalesReturns())
                .setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateGrossProfit(BusinessContextSnapshot s) {
        return calculateNetSales(s)
                .subtract(s.costOfGoodsSold())
                .setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateNetOperatingProfit(BusinessContextSnapshot s) {
        return calculateGrossProfit(s)
                .subtract(s.operatingExpenses())
                .setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateProfitMarginPercent(BusinessContextSnapshot s) {
        BigDecimal netSales = calculateNetSales(s);
        if (netSales.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return calculateNetOperatingProfit(s)
                .multiply(BigDecimal.valueOf(100))
                .divide(netSales, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateMomGrowthPercent(BusinessContextSnapshot s) {
        BigDecimal prev = s.previousMonthNetSales();
        if (prev == null || prev.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return calculateNetSales(s)
                .subtract(prev)
                .multiply(BigDecimal.valueOf(100))
                .divide(prev, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateTotalCustomerOutstanding(BusinessContextSnapshot s) {
        return s.overdueCustomers().stream()
                .map(BusinessContextSnapshot.OverdueCustomerItem::outstandingAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateTotalSupplierOutstanding(BusinessContextSnapshot s) {
        return s.supplierDues().stream()
                .map(BusinessContextSnapshot.SupplierDueItem::outstandingAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }
}
