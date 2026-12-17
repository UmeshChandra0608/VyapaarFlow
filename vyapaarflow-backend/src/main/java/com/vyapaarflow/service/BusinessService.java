package com.vyapaarflow.service;

import com.vyapaarflow.dto.BusinessProfileResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse.PaymentQrMetaRequest;
import com.vyapaarflow.dto.BusinessSettingsResponse.PaymentQrResponse;
import com.vyapaarflow.entity.Business;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.repository.BusinessRepository;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;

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
        if (request.paymentDisplayName() != null) {
            settings.setPaymentDisplayName(trimToNull(request.paymentDisplayName()));
        }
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

    public PaymentQrResponse getPaymentQr() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        return toPaymentQrResponse(settings);
    }

    @Transactional
    public PaymentQrResponse updatePaymentQrMeta(PaymentQrMetaRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        settings.setUpiId(trimToNull(request.upiId()));
        settings.setPaymentDisplayName(trimToNull(request.paymentDisplayName()));
        settings.setPaymentInstructions(trimToNull(request.paymentInstructions()));
        BusinessSettings saved = settingsRepository.save(settings);
        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                "PAYMENT_QR_META_UPDATED",
                "BUSINESS_SETTINGS",
                saved.getId(),
                "Updated payment QR UPI/display metadata"
        );
        return toPaymentQrResponse(saved);
    }

    @Transactional
    public PaymentQrResponse uploadPaymentQr(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please select a PNG, JPG, or WEBP QR image file.");
        }
        if (file.getSize() > 512 * 1024) {
            throw new BadRequestException("QR image file must not exceed 512 KB.");
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "";
        if (!Set.of("image/png", "image/jpeg", "image/jpg", "image/webp").contains(contentType)) {
            throw new BadRequestException("Only PNG, JPEG, or WEBP QR images are allowed.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded QR image.");
        }
        String detectedMime = detectImageMime(bytes);
        if (detectedMime == null) {
            throw new BadRequestException("Uploaded file is not a valid PNG, JPEG, or WEBP image.");
        }

        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        String dataUrl = "data:" + detectedMime + ";base64," + Base64.getEncoder().encodeToString(bytes);
        settings.setPaymentQrData(dataUrl);
        settings.setPaymentQrMimeType(detectedMime);
        settings.setPaymentQrUpdatedAt(Instant.now());
        BusinessSettings saved = settingsRepository.save(settings);

        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                "PAYMENT_QR_UPLOADED",
                "BUSINESS_SETTINGS",
                saved.getId(),
                "Uploaded owner payment QR image (" + detectedMime + ")"
        );
        return toPaymentQrResponse(saved);
    }

    @Transactional
    public PaymentQrResponse removePaymentQr() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        settings.setPaymentQrData(null);
        settings.setPaymentQrMimeType(null);
        settings.setPaymentQrUpdatedAt(null);
        BusinessSettings saved = settingsRepository.save(settings);

        auditLogService.log(
                businessId,
                tenantContext.getCurrentUserId(),
                "PAYMENT_QR_REMOVED",
                "BUSINESS_SETTINGS",
                saved.getId(),
                "Removed owner payment QR image"
        );
        return toPaymentQrResponse(saved);
    }

    private String detectImageMime(byte[] bytes) {
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50
                && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return "image/png";
        }
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return null;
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
                settings.getPaymentDisplayName(),
                settings.getPaymentInstructions(),
                settings.isTaxEnabled(),
                settings.getDefaultTaxRate(),
                settings.isReminderEnabled(),
                settings.isAllowNegativeStock(),
                settings.getPaymentQrData() != null && !settings.getPaymentQrData().isBlank(),
                settings.getPaymentQrUpdatedAt()
        );
    }

    private PaymentQrResponse toPaymentQrResponse(BusinessSettings settings) {
        boolean configured = settings.getPaymentQrData() != null && !settings.getPaymentQrData().isBlank();
        return new PaymentQrResponse(
                configured,
                settings.getUpiId(),
                settings.getPaymentDisplayName(),
                settings.getPaymentInstructions(),
                settings.getPaymentQrMimeType(),
                configured ? settings.getPaymentQrData() : null,
                settings.getPaymentQrUpdatedAt()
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
