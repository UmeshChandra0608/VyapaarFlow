package com.vyapaarflow.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Per-business operational, payment, credit term, and reminder preferences.
 */
@Entity
@Table(name = "business_settings")
public class BusinessSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_id", nullable = false, unique = true)
    private Long businessId;

    @Column(name = "currency_code", nullable = false, length = 10)
    private String currencyCode = "INR";

    @Column(name = "default_credit_days", nullable = false)
    private Integer defaultCreditDays = 15;

    @Column(name = "upi_id", length = 120)
    private String upiId;

    @Column(name = "payment_display_name", length = 120)
    private String paymentDisplayName;

    @Column(name = "payment_instructions", length = 500)
    private String paymentInstructions;

    @Lob
    @Column(name = "payment_qr_data", columnDefinition = "MEDIUMTEXT")
    private String paymentQrData;

    @Column(name = "payment_qr_mime_type", length = 60)
    private String paymentQrMimeType;

    @Column(name = "payment_qr_updated_at")
    private Instant paymentQrUpdatedAt;

    @Column(name = "tax_enabled", nullable = false)
    private boolean taxEnabled = false;

    @Column(name = "default_tax_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal defaultTaxRate = BigDecimal.ZERO;

    @Column(name = "reminder_enabled", nullable = false)
    private boolean reminderEnabled = true;

    @Column(name = "allow_negative_stock", nullable = false)
    private boolean allowNegativeStock = false;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getBusinessId() { return businessId; }
    public void setBusinessId(Long businessId) { this.businessId = businessId; }

    public String getCurrencyCode() { return currencyCode; }
    public void setCurrencyCode(String currencyCode) { this.currencyCode = currencyCode; }

    public Integer getDefaultCreditDays() { return defaultCreditDays; }
    public void setDefaultCreditDays(Integer defaultCreditDays) { this.defaultCreditDays = defaultCreditDays; }

    public String getUpiId() { return upiId; }
    public void setUpiId(String upiId) { this.upiId = upiId; }

    public String getPaymentDisplayName() { return paymentDisplayName; }
    public void setPaymentDisplayName(String paymentDisplayName) { this.paymentDisplayName = paymentDisplayName; }

    public String getPaymentInstructions() { return paymentInstructions; }
    public void setPaymentInstructions(String paymentInstructions) { this.paymentInstructions = paymentInstructions; }

    public String getPaymentQrData() { return paymentQrData; }
    public void setPaymentQrData(String paymentQrData) { this.paymentQrData = paymentQrData; }

    public String getPaymentQrMimeType() { return paymentQrMimeType; }
    public void setPaymentQrMimeType(String paymentQrMimeType) { this.paymentQrMimeType = paymentQrMimeType; }

    public Instant getPaymentQrUpdatedAt() { return paymentQrUpdatedAt; }
    public void setPaymentQrUpdatedAt(Instant paymentQrUpdatedAt) { this.paymentQrUpdatedAt = paymentQrUpdatedAt; }

    public boolean isTaxEnabled() { return taxEnabled; }
    public void setTaxEnabled(boolean taxEnabled) { this.taxEnabled = taxEnabled; }

    public BigDecimal getDefaultTaxRate() { return defaultTaxRate; }
    public void setDefaultTaxRate(BigDecimal defaultTaxRate) { this.defaultTaxRate = defaultTaxRate; }

    public boolean isReminderEnabled() { return reminderEnabled; }
    public void setReminderEnabled(boolean reminderEnabled) { this.reminderEnabled = reminderEnabled; }

    public boolean isAllowNegativeStock() { return allowNegativeStock; }
    public void setAllowNegativeStock(boolean allowNegativeStock) { this.allowNegativeStock = allowNegativeStock; }

    public Instant getUpdatedAt() { return updatedAt; }
}
