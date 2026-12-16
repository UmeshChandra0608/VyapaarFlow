package com.vyapaarflow.controller;

import com.vyapaarflow.agent.AgentService;
import com.vyapaarflow.agent.dto.AgentSummaryDto;
import com.vyapaarflow.agent.dto.AgentTaskResponse;
import com.vyapaarflow.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Exposes controlled Agentic AI monitoring, pause/resume, execution, and owner approval endpoints.
 */
@RestController
@RequestMapping("/api/agents")
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AgentSummaryDto>>> listAgents() {
        return ResponseEntity.ok(ApiResponse.ok("Agents loaded.", agentService.listAgents()));
    }

    @GetMapping("/tasks")
    public ResponseEntity<ApiResponse<List<AgentTaskResponse>>> listTasks() {
        return ResponseEntity.ok(ApiResponse.ok("Agent execution history loaded.", agentService.listTasks()));
    }

    @PostMapping("/{agentType}/run")
    public ResponseEntity<ApiResponse<AgentTaskResponse>> runAgent(@PathVariable String agentType) {
        AgentTaskResponse task = agentService.runAgent(agentType);
        String msg = task.duplicatePrevented()
                ? "Duplicate execution prevented for today; returning existing task."
                : "Agent executed successfully.";
        return ResponseEntity.ok(ApiResponse.ok(msg, task));
    }

    @PostMapping("/{agentType}/pause")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<AgentSummaryDto>> pauseAgent(@PathVariable String agentType) {
        return ResponseEntity.ok(ApiResponse.ok("Agent paused.", agentService.setAgentEnabled(agentType, false)));
    }

    @PostMapping("/{agentType}/resume")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<AgentSummaryDto>> resumeAgent(@PathVariable String agentType) {
        return ResponseEntity.ok(ApiResponse.ok("Agent resumed.", agentService.setAgentEnabled(agentType, true)));
    }

    @PostMapping("/tasks/{taskId}/approve")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<AgentTaskResponse>> approveTask(@PathVariable Long taskId) {
        return ResponseEntity.ok(ApiResponse.ok("Agent task approved by owner.", agentService.approveTask(taskId)));
    }

    @PostMapping("/tasks/{taskId}/dismiss")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<AgentTaskResponse>> dismissTask(@PathVariable Long taskId) {
        return ResponseEntity.ok(ApiResponse.ok("Agent task dismissed by owner.", agentService.dismissTask(taskId)));
    }
}
