package com.vyapaarflow.ai.dto;

public record AiProviderStatusResponse(
        boolean aiEnabled,
        String activeProvider,
        boolean ollamaReachable,
        String ollamaBaseUrl,
        String configuredModel,
        boolean modelAvailable,
        String dataMode,
        String statusMessage
) {
}
