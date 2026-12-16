package com.vyapaarflow.agent.dto;

import java.time.Instant;

public record AgentSummaryDto(
        String agentType,
        String displayName,
        String description,
        boolean sensitiveExternalAction,
        boolean enabled,
        Instant lastRunAt
) {
}
