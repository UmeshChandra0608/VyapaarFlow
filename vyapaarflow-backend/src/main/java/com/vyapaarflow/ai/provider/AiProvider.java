package com.vyapaarflow.ai.provider;

import com.vyapaarflow.ai.service.AiIntentClassifier;

import java.util.List;
import java.util.Map;

/**
 * Abstraction over local/free AI inference providers and deterministic fallback.
 */
public interface AiProvider {

    record GenerationRequest(
            String businessName,
            String question,
            AiIntentClassifier.BusinessIntent intent,
            String dataMode,
            Map<String, Object> verifiedMetrics,
            List<String> deterministicRecommendations
    ) {
    }

    record GenerationResult(
            String providerUsed,
            String modelUsed,
            boolean llmEnhanced,
            String answer
    ) {
    }

    String getProviderCode();

    boolean isAvailable();

    GenerationResult generate(GenerationRequest request);
}
