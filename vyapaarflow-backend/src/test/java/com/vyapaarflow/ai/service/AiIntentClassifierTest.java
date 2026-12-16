package com.vyapaarflow.ai.service;

import com.vyapaarflow.ai.service.AiIntentClassifier.BusinessIntent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AiIntentClassifierTest {

    private final AiIntentClassifier classifier = new AiIntentClassifier(new DeterministicFinancialCalculator());

    @Test
    void classifiesCoreBusinessQuestionsToExpectedIntents() {
        assertEquals(BusinessIntent.INVENTORY_AND_LOW_STOCK, classifier.classify("Which products need restocking?"));
        assertEquals(BusinessIntent.CUSTOMER_RECEIVABLES, classifier.classify("How much money do customers owe me?"));
        assertEquals(BusinessIntent.SUPPLIER_PAYABLES, classifier.classify("How much do I owe suppliers?"));
        assertEquals(BusinessIntent.PROFIT_AND_EXPENSES, classifier.classify("What is my actual net operating profit and margin?"));
        assertEquals(BusinessIntent.BUSINESS_TRENDS, classifier.classify("Compare this month with last month"));
        assertEquals(BusinessIntent.SALES_PERFORMANCE, classifier.classify("How much did I collect through UPI and what are today's sales?"));
    }
}
