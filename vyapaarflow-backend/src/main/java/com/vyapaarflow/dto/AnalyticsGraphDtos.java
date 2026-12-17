package com.vyapaarflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public class AnalyticsGraphDtos {

    public record SeriesItem(String name, List<BigDecimal> values) {}

    public record ChartDatasetResponse(
            String chartKey,
            String title,
            String subtitle,
            String chartType,
            String currencyCode,
            String valueKind,
            List<String> labels,
            List<SeriesItem> series,
            String emptyMessage
    ) {}

    public record BusinessGraphsResponse(
            String range,
            String rangeLabel,
            String currencyCode,
            String dataMode,
            String dataNotice,
            Map<String, Object> summaryKpis,
            List<ChartDatasetResponse> charts
    ) {}

    public record AiChartRequest(
            @NotBlank(message = "Analysis question is required")
            @Size(max = 500)
            String question,
            String range
    ) {}

    public record AiChartResponse(
            String question,
            String range,
            String selectedChartKey,
            String selectedChartType,
            String providerUsed,
            String modelUsed,
            boolean llmEnhanced,
            boolean fallbackUsed,
            String validationNote,
            ChartDatasetResponse chart,
            String explanation,
            List<String> keyInsights
    ) {}
}
