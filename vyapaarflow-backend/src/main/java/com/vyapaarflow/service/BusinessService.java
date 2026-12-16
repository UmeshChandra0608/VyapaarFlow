package com.vyapaarflow.service;

import com.vyapaarflow.dto.BusinessProfileResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse;
import com.vyapaarflow.entity.Business;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.BusinessRepository;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages tenant-isolated business profile and operational settings.
 */
@Service
public class BusinessService {

    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final TenantContext tenantContext;
    private final AuditLogService auditLogService;

    public BusinessService(
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            TenantContext tenantContext,
            AuditLogService auditLogService) {
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.tenantContext = tenantContext;
        this.auditLogService = auditLogService;
    }

    public BusinessProfileResponse getProfile() {
        return getProfileForBusiness(tenantContext.getCurrentBusinessId());
    }

    public BusinessProfileResponse getProfileForBusiness(Long businessId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business profile not found."));
        return toProfileResponse(business);
    }

    @Transactional
    public BusinessProfileResponse updateProfile(BusinessProfileResponse.UpdateRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business profile not found."));

        business.setBusinessName(request.businessName().trim());
        business.setBusinessType(request.businessType().trim());
        business.setPhone(request.phone().trim());
        business.setEmail(trimToNull(request.email()));
        business.setAddress(trimToNull(request.address()));
        business.setGstNumber(trimToNull(request.gstNumber()));

        Business saved = businessRepository.save(business);
        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                "BUSINESS_PROFILE_UPDATED",
                "BUSINESS",
                businessId,
                "Updated business profile for " + saved.getBusinessName()
        );
        return toProfileResponse(saved);
    }

    public BusinessSettingsResponse getSettings() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        return toSettingsResponse(settings);
    }

    @Transactional
    public BusinessSettingsResponse updateSettings(BusinessSettingsResponse.UpdateRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        settings.setCurrencyCode(request.currencyCode().trim().toUpperCase());
        settings.setDefaultCreditDays(request.defaultCreditDays());
        settings.setUpiId(trimToNull(request.upiId()));
        settings.setPaymentInstructions(trimToNull(request.paymentInstructions()));
        settings.setTaxEnabled(request.taxEnabled());
        settings.setDefaultTaxRate(request.defaultTaxRate());
        settings.setReminderEnabled(request.reminderEnabled());
        settings.setAllowNegativeStock(request.allowNegativeStock());

        BusinessSettings saved = settingsRepository.save(settings);
        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                "BUSINESS_SETTINGS_UPDATED",
                "BUSINESS_SETTINGS",
                saved.getId(),
                "Updated credit, tax, payment, and reminder settings"
        );
        return toSettingsResponse(saved);
    }

    public BusinessProfileResponse toProfileResponse(Business business) {
        return new BusinessProfileResponse(
                business.getId(),
                business.getBusinessName(),
                business.getBusinessType(),
                business.getPhone(),
                business.getEmail(),
                business.getAddress(),
                business.getGstNumber(),
                business.getStatus(),
                business.getCreatedAt()
        );
    }

    private BusinessSettingsResponse toSettingsResponse(BusinessSettings settings) {
        return new BusinessSettingsResponse(
                settings.getBusinessId(),
                settings.getCurrencyCode(),
                settings.getDefaultCreditDays(),
                settings.getUpiId(),
                settings.getPaymentInstructions(),
                settings.isTaxEnabled(),
                settings.getDefaultTaxRate(),
                settings.isReminderEnabled(),
                settings.isAllowNegativeStock()
        );
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
