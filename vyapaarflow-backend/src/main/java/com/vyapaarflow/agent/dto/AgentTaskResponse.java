package com.vyapaarflow.agent.dto;

import java.time.Instant;

public record AgentTaskResponse(
        Long id,
        Long businessId,
        String agentType,
        String dedupKey,
        String status,
        boolean requiresOwnerApproval,
        String title,
        String summary,
        String recommendedAction,
        String dataMode,
        boolean duplicatePrevented,
        int retryCount,
        String errorMessage,
        Long approvedByUserId,
        Instant approvedAt,
        Instant executedAt
) {
}
