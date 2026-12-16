package com.vyapaarflow.controller;

import com.vyapaarflow.ai.dto.AiChatRequest;
import com.vyapaarflow.ai.dto.AiChatResponse;
import com.vyapaarflow.ai.dto.AiOverviewResponse;
import com.vyapaarflow.ai.dto.AiProviderStatusResponse;
import com.vyapaarflow.ai.service.AiAssistantService;
import com.vyapaarflow.dto.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Exposes tenant-isolated Generative AI Business Intelligence endpoints.
 */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiAssistantService aiAssistantService;

    public AiController(AiAssistantService aiAssistantService) {
        this.aiAssistantService = aiAssistantService;
    }

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<AiProviderStatusResponse>> getStatus() {
        return ResponseEntity.ok(ApiResponse.ok("AI provider status loaded.", aiAssistantService.getProviderStatus()));
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<AiOverviewResponse>> getOverview() {
        return ResponseEntity.ok(ApiResponse.ok("Business intelligence overview loaded.", aiAssistantService.getBusinessOverview()));
    }

    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<AiChatResponse>> chat(@Valid @RequestBody AiChatRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("AI analysis generated.", aiAssistantService.askQuestion(request)));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<AiChatResponse>>> history() {
        return ResponseEntity.ok(ApiResponse.ok("AI interaction history loaded.", aiAssistantService.getHistory()));
    }
}
