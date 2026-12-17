package com.vyapaarflow.ai.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * Local, zero-subscription LLM provider backed by Ollama (/api/tags and /api/generate).
 */
@Component
public class OllamaAiProvider implements AiProvider {

    public static final String PROVIDER_CODE = "OLLAMA";

    private final boolean aiEnabled;
    private final String baseUrl;
    private final String configuredModel;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public OllamaAiProvider(
            @Value("${app.ai.enabled:true}") boolean aiEnabled,
            @Value("${app.ai.ollama.base-url:http://localhost:11434}") String baseUrl,
            @Value("${app.ai.ollama.model:llama3.2:latest}") String configuredModel,
            @Value("${app.ai.ollama.timeout-ms:20000}") int timeoutMs,
            ObjectMapper objectMapper) {
        this.aiEnabled = aiEnabled;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.configuredModel = configuredModel;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(timeoutMs, 3000));
        factory.setReadTimeout(timeoutMs);

        this.restClient = RestClient.builder()
                .baseUrl(this.baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public String getProviderCode() {
        return PROVIDER_CODE;
    }

    public boolean isAiEnabled() {
        return aiEnabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getConfiguredModel() {
        return configuredModel;
    }

    public record ProbeStatus(boolean reachable, boolean modelAvailable) {}

    public ProbeStatus probe() {
        if (!aiEnabled) {
            return new ProbeStatus(false, false);
        }
        try {
            String body = restClient.get()
                    .uri("/api/tags")
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                return new ProbeStatus(false, false);
            }
            JsonNode root = objectMapper.readTree(body);
            JsonNode models = root.path("models");
            boolean found = false;
            if (models.isArray()) {
                for (JsonNode modelNode : models) {
                    String name = modelNode.path("name").asText("");
                    if (name.equalsIgnoreCase(configuredModel)
                            || name.startsWith(configuredModel + ":")) {
                        found = true;
                        break;
                    }
                }
            }
            return new ProbeStatus(true, found);
        } catch (Exception ex) {
            return new ProbeStatus(false, false);
        }
    }

    @Override
    public boolean isAvailable() {
        ProbeStatus status = probe();
        return status.reachable() && status.modelAvailable();
    }

    @Override
    public GenerationResult generate(GenerationRequest request) {
        try {
            String metricsJson = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(request.verifiedMetrics());

            String prompt = """
                    You are VyapaarFlow's controlled business analyst for an SME owner.
                    Rules:
                    1. Use ONLY the verified JSON numbers below. Never invent or guess any figure, SKU, or customer name.
                    2. If sales, products, receivables, or payables are 0 or empty lists, explicitly state that no records exist yet rather than assuming activity.
                    3. Answer the owner's question concisely in 3-4 clear sentences, then give 2 practical takeaways.
                    4. Do not output SQL or code.

                    Business: %s
                    Intent: %s
                    Owner Question: %s

                    Verified Business Metrics (JSON):
                    %s
                    """.formatted(
                    request.businessName(),
                    request.intent().name(),
                    request.question(),
                    metricsJson
            );

            Map<String, Object> payload = Map.of(
                    "model", configuredModel,
                    "prompt", prompt,
                    "stream", false,
                    "options", Map.of("temperature", 0.2, "num_predict", 200)
            );

            String raw = restClient.post()
                    .uri("/api/generate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);

            if (raw == null || raw.isBlank()) {
                throw new IllegalStateException("Empty response from Ollama");
            }

            JsonNode root = objectMapper.readTree(raw);
            String text = root.path("response").asText("").trim();
            if (text.isEmpty()) {
                throw new IllegalStateException("Blank response text from Ollama");
            }

            return new GenerationResult(PROVIDER_CODE, configuredModel, true, text);
        } catch (Exception ex) {
            throw new IllegalStateException("Ollama inference failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Requests a constrained JSON chart recommendation from Ollama using only precomputed metrics.
     * Callers must validate the returned chartKey and chartType against allowlisted server values.
     */
    public String generateRawPrompt(String prompt, int maxTokens) {
        Map<String, Object> payload = Map.of(
                "model", configuredModel,
                "prompt", prompt,
                "stream", false,
                "options", Map.of("temperature", 0.1, "num_predict", maxTokens)
        );
        String raw = restClient.post()
                .uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(String.class);
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Empty response from Ollama");
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            String text = root.path("response").asText("").trim();
            if (text.isEmpty()) {
                throw new IllegalStateException("Blank response text from Ollama");
            }
            return text;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid Ollama JSON envelope: " + ex.getMessage(), ex);
        }
    }
}
