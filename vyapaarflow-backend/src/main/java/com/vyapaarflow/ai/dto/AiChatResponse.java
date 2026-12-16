package com.vyapaarflow.ai.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AiChatResponse(
        Long interactionId,
        String question,
        String intent,
        String dataMode,
        String dataNotice,
        String providerUsed,
        String modelUsed,
        boolean llmEnhanced,
        Map<String, Object> verifiedMetrics,
        String answer,
        List<String> recommendedActions,
        Instant createdAt
) {
}
