package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.BusinessProfileResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse;
import com.vyapaarflow.service.BusinessService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * Exposes tenant-scoped business profile and operational settings endpoints.
 */
@RestController
@RequestMapping("/api/business")
public class BusinessController {

    private final BusinessService businessService;

    public BusinessController(BusinessService businessService) {
        this.businessService = businessService;
    }

    @GetMapping("/profile")
    public ResponseEntity<ApiResponse<BusinessProfileResponse>> getProfile() {
        return ResponseEntity.ok(ApiResponse.ok("Business profile loaded.", businessService.getProfile()));
    }

    @PutMapping("/profile")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<BusinessProfileResponse>> updateProfile(
            @Valid @RequestBody BusinessProfileResponse.UpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Business profile updated.", businessService.updateProfile(request)));
    }

    @GetMapping("/settings")
    public ResponseEntity<ApiResponse<BusinessSettingsResponse>> getSettings() {
        return ResponseEntity.ok(ApiResponse.ok("Business settings loaded.", businessService.getSettings()));
    }

    @PutMapping("/settings")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<BusinessSettingsResponse>> updateSettings(
            @Valid @RequestBody BusinessSettingsResponse.UpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok("Business settings updated.", businessService.updateSettings(request)));
    }
}
