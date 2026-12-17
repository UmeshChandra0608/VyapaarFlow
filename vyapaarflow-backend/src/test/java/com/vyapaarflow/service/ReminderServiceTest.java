package com.vyapaarflow.service;

import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.notification.*;
import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.NotificationDtos.SendReminderRequest;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import com.vyapaarflow.service.ReminderService.ReminderItemDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReminderServiceTest {

    private static final String PNG_B64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";

    @Mock private CustomerReminderRepository reminderRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private SaleRepository saleRepository;
    @Mock private BusinessRepository businessRepository;
    @Mock private BusinessSettingsRepository settingsRepository;
    @Mock private AuditLogRepository auditLogRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private TenantContext tenantContext;
    @Mock private MetaWhatsAppCloudProvider whatsAppProvider;
    @Mock private ConfigurableSmsProvider smsProvider;
    @Mock private SmtpEmailClient smtpEmailClient;
    @Mock private SignedQrService signedQrService;

    private ReminderService reminderService;

    private Business business;
    private BusinessSettings settings;
    private Customer customer;
    private CustomerReminder reminder;

    @BeforeEach
    void setUp() {
        reminderService = new ReminderService(
                reminderRepository, customerRepository, saleRepository,
                businessRepository, settingsRepository, auditLogRepository,
                auditLogService, tenantContext, whatsAppProvider,
                smsProvider, smtpEmailClient, signedQrService);

        business = new Business();
        business.setId(10L);
        business.setBusinessName("Sharma Stores");

        settings = new BusinessSettings();
        settings.setBusinessId(10L);
        settings.setCurrencyCode("INR");
        settings.setPaymentDisplayName("Sharma Stores UPI");
        settings.setUpiId("sharma@upi");
        settings.setPaymentQrMimeType("image/png");
        settings.setPaymentQrData("data:image/png;base64," + PNG_B64);

        customer = new Customer();
        ReflectionTestUtils.setField(customer, "id", 55L);
        customer.setBusinessId(10L);
        customer.setName("Ramesh Traders");
        customer.setPhone("9876543210");
        customer.setEmail("ramesh@example.com");

        reminder = new CustomerReminder();
        ReflectionTestUtils.setField(reminder, "id", 99L);
        reminder.setBusinessId(10L);
        reminder.setCustomerId(55L);
        reminder.setInvoiceNumber("INV-2026-101");
        reminder.setDueDate(LocalDate.now().minusDays(3));
        reminder.setOutstandingAmount(new BigDecimal("1250.00"));
        reminder.setMessageText("Hello Ramesh Traders, please pay INR 1250.00.");
        reminder.setQrIncluded(true);
        reminder.setStatus("APPROVED");
        reminder.setDeliveryChannel("NONE");
        reminder.setDedupKey("REM:55:1:2026-12-16");

        lenient().when(tenantContext.getCurrentBusinessId()).thenReturn(10L);
        lenient().when(tenantContext.getCurrentUserId()).thenReturn(1L);
        lenient().when(reminderRepository.findByIdAndBusinessId(99L, 10L)).thenReturn(Optional.of(reminder));
        lenient().when(reminderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(customerRepository.findByIdAndBusinessId(55L, 10L)).thenReturn(Optional.of(customer));
        lenient().when(businessRepository.findById(10L)).thenReturn(Optional.of(business));
        lenient().when(settingsRepository.findByBusinessId(10L)).thenReturn(Optional.of(settings));
        lenient().when(auditLogRepository.findTop100ByBusinessIdAndEntityTypeOrderByCreatedAtDescIdDesc(10L, "CUSTOMER_REMINDER"))
                .thenReturn(List.of());
    }

    @Test
    void enforcesApprovalGateDuplicateSendPreventionAndConfiguredCheck() {
        reminder.setStatus("PENDING_APPROVAL");
        assertThrows(ConflictException.class, () ->
                reminderService.sendReminder(99L, new SendReminderRequest("WHATSAPP", null)));

        reminder.setStatus("ACCEPTED");
        reminder.setDeliveryChannel("WHATSAPP");
        assertThrows(ConflictException.class, () ->
                reminderService.sendReminder(99L, new SendReminderRequest("WHATSAPP", null)));

        reminder.setStatus("APPROVED");
        when(whatsAppProvider.isConfigured()).thenReturn(false);
        BadRequestException notCfg = assertThrows(BadRequestException.class, () ->
                reminderService.sendReminder(99L, new SendReminderRequest("WHATSAPP", null)));
        assertTrue(notCfg.getMessage().contains("NOT CONFIGURED"));
        verify(whatsAppProvider, never()).sendReminder(any(), any(), any());
    }

    @Test
    void handlesFailureRetryAuditHistoryWithoutFalseSentAndDeliversTenantQr() {
        when(whatsAppProvider.isConfigured()).thenReturn(true);
        when(whatsAppProvider.sendReminder(eq("9876543210"), anyString(), argThat(Optional::isPresent)))
                .thenReturn(new DeliveryResult(false, true, "WHATSAPP", "FAILED", null, "Meta API timeout"))
                .thenReturn(new DeliveryResult(true, false, "WHATSAPP", "ACCEPTED", "wamid.ok.1", null));

        // Attempt 1 fails -> status must be FAILED, NOT SENT
        ReminderItemDto afterFail = reminderService.sendReminder(99L, new SendReminderRequest("WHATSAPP", null));
        assertEquals("FAILED", afterFail.status());
        assertEquals("WHATSAPP", afterFail.deliveryChannel());
        verify(auditLogService).log(eq(10L), eq(1L), eq("REMINDER_DELIVERY_FAILED"),
                eq("CUSTOMER_REMINDER"), eq(99L), contains("attempt=1"));

        // Attempt 2 (retry allowed from FAILED) succeeds -> ACCEPTED
        ReminderItemDto afterRetry = reminderService.sendReminder(99L, new SendReminderRequest("WHATSAPP", null));
        assertEquals("ACCEPTED", afterRetry.status());
        verify(auditLogService).log(eq(10L), eq(1L), eq("REMINDER_DELIVERY_ACCEPTED"),
                eq("CUSTOMER_REMINDER"), eq(99L), contains("msgId=wamid.ok.1"));
    }

    @Test
    void deliversEmailAndSmsWithoutFalseQrAttachmentClaims() {
        when(smtpEmailClient.isConfigured()).thenReturn(true);
        when(smtpEmailClient.sendEmail(eq("ramesh@example.com"), contains("INV-2026-101"),
                anyString(), contains("cid:owner-payment-qr"), argThat(Optional::isPresent)))
                .thenReturn(new DeliveryResult(true, false, "EMAIL", "SENT", "<vf-1@test>", null));

        ReminderItemDto emailRes = reminderService.sendReminder(99L, new SendReminderRequest("EMAIL", null));
        assertEquals("SENT", emailRes.status());
        assertEquals("EMAIL", emailRes.deliveryChannel());
        assertTrue(emailRes.qrIncluded());

        // Reset to APPROVED for SMS check with public QR URL
        reminder.setStatus("APPROVED");
        when(smsProvider.isConfigured()).thenReturn(true);
        when(signedQrService.buildSignedQrUrlIfPublic(settings))
                .thenReturn(Optional.of("https://shop.test/api/public/qr/10?exp=999&sig=abc"));
        when(smsProvider.sendSms(eq("9876543210"), contains("https://shop.test/api/public/qr/10"), anyString()))
                .thenReturn(new DeliveryResult(true, false, "SMS", "SENT", "SM123", null));

        ReminderItemDto smsRes = reminderService.sendReminder(99L, new SendReminderRequest("SMS", null));
        assertEquals("SENT", smsRes.status());
        assertEquals("SMS", smsRes.deliveryChannel());
        assertFalse(smsRes.qrIncluded());
    }
}
