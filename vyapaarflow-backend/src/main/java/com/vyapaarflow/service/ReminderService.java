package com.vyapaarflow.service;

import com.vyapaarflow.entity.*;
import com.vyapaarflow.exception.BadRequestException;
import com.vyapaarflow.exception.ConflictException;
import com.vyapaarflow.exception.ResourceNotFoundException;
import com.vyapaarflow.notification.*;
import com.vyapaarflow.notification.NotificationDtos.*;
import com.vyapaarflow.notification.SignedQrService.QrBinary;
import com.vyapaarflow.repository.*;
import com.vyapaarflow.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Prepares, deduplicates, approves, dispatches, retries, and tracks customer payment reminders
 * bundled with the business owner's configured payment QR and honest delivery states.
 */
@Service
public class ReminderService {

    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");
    private static final Set<String> TERMINAL_SENT_STATES = Set.of("ACCEPTED", "SENT", "DELIVERED", "READ");

    public record ReminderItemDto(
            Long id,
            Long customerId,
            String customerName,
            String customerPhone,
            String customerEmail,
            Long saleId,
            Long agentTaskId,
            String invoiceNumber,
            LocalDate dueDate,
            BigDecimal outstandingAmount,
            String messageText,
            boolean qrIncluded,
            String status,
            String deliveryChannel,
            String providerStatus,
            String providerMessageId,
            String lastError,
            int retryCount,
            Instant createdAt,
            Instant approvedAt,
            Instant sharedAt
    ) {}

    public record RemindersOverviewDto(
            boolean reminderEnabled,
            boolean qrConfigured,
            String upiId,
            String paymentDisplayName,
            String qrDataUrl,
            boolean externalProviderConfigured,
            String providerNotice,
            List<ChannelStatusDto> channels,
            List<ReminderItemDto> reminders,
            List<DeliveryHistoryEntry> deliveryHistory
    ) {}

    private final CustomerReminderRepository reminderRepository;
    private final CustomerRepository customerRepository;
    private final SaleRepository saleRepository;
    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditLogService auditLogService;
    private final TenantContext tenantContext;
    private final MetaWhatsAppCloudProvider whatsAppProvider;
    private final ConfigurableSmsProvider smsProvider;
    private final SmtpEmailClient smtpEmailClient;
    private final SignedQrService signedQrService;

    public ReminderService(
            CustomerReminderRepository reminderRepository,
            CustomerRepository customerRepository,
            SaleRepository saleRepository,
            BusinessRepository businessRepository,
            BusinessSettingsRepository settingsRepository,
            AuditLogRepository auditLogRepository,
            AuditLogService auditLogService,
            TenantContext tenantContext,
            MetaWhatsAppCloudProvider whatsAppProvider,
            ConfigurableSmsProvider smsProvider,
            SmtpEmailClient smtpEmailClient,
            SignedQrService signedQrService) {
        this.reminderRepository = reminderRepository;
        this.customerRepository = customerRepository;
        this.saleRepository = saleRepository;
        this.businessRepository = businessRepository;
        this.settingsRepository = settingsRepository;
        this.auditLogRepository = auditLogRepository;
        this.auditLogService = auditLogService;
        this.tenantContext = tenantContext;
        this.whatsAppProvider = whatsAppProvider;
        this.smsProvider = smsProvider;
        this.smtpEmailClient = smtpEmailClient;
        this.signedQrService = signedQrService;
    }

    public NotificationChannelsStatusResponse getChannelStatuses() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));
        boolean qrConfigured = settings.getPaymentQrData() != null && !settings.getPaymentQrData().isBlank();
        return new NotificationChannelsStatusResponse(qrConfigured, buildChannelStatuses());
    }

    public RemindersOverviewDto listReminders() {
        Long businessId = tenantContext.getCurrentBusinessId();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        Map<Long, Customer> custMap = new HashMap<>();
        for (Customer c : customerRepository.findAllByBusinessIdOrderByNameAsc(businessId)) {
            custMap.put(c.getId(), c);
        }

        List<AuditLog> auditLogs = auditLogRepository
                .findTop100ByBusinessIdAndEntityTypeOrderByCreatedAtDescIdDesc(businessId, "CUSTOMER_REMINDER");
        Map<Long, List<AuditLog>> logsByReminder = new HashMap<>();
        for (AuditLog al : auditLogs) {
            if (al.getEntityId() != null) {
                logsByReminder.computeIfAbsent(al.getEntityId(), k -> new ArrayList<>()).add(al);
            }
        }

        boolean qrConfigured = settings.getPaymentQrData() != null && !settings.getPaymentQrData().isBlank();
        List<ChannelStatusDto> channels = buildChannelStatuses();
        boolean anyExternalConfigured = whatsAppProvider.isConfigured()
                || smsProvider.isConfigured()
                || smtpEmailClient.isConfigured();

        List<ReminderItemDto> items = reminderRepository
                .findTop50ByBusinessIdOrderByCreatedAtDescIdDesc(businessId)
                .stream()
                .map(r -> toDto(r, custMap.get(r.getCustomerId()), logsByReminder.getOrDefault(r.getId(), List.of())))
                .toList();

        List<DeliveryHistoryEntry> history = auditLogs.stream()
                .limit(25)
                .map(al -> new DeliveryHistoryEntry(al.getId(), al.getEntityId(), al.getAction(), al.getDetails(), al.getCreatedAt()))
                .toList();

        String notice = anyExternalConfigured
                ? "Configured external delivery providers are active for owner-approved reminders. Manual QR sharing remains available."
                : "No external WhatsApp/SMS/SMTP provider is configured. Approved reminders can be copied and shared manually along with the shop owner's payment QR.";

        return new RemindersOverviewDto(
                settings.isReminderEnabled(),
                qrConfigured,
                settings.getUpiId(),
                settings.getPaymentDisplayName(),
                qrConfigured ? settings.getPaymentQrData() : null,
                anyExternalConfigured,
                notice,
                channels,
                items,
                history
        );
    }

    @Transactional
    public int generateDueRemindersForTask(Long businessId, Long agentTaskId) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found."));
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        if (!settings.isReminderEnabled()) {
            return 0;
        }

        LocalDate today = LocalDate.now(BIZ_ZONE);
        List<Customer> eligibleCustomers = customerRepository.findAllByBusinessIdOrderByNameAsc(businessId)
                .stream()
                .filter(c -> !c.isReminderOptOut())
                .filter(c -> c.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        if (eligibleCustomers.isEmpty()) {
            return 0;
        }

        List<Sale> openSales = saleRepository.findAllByBusinessIdOrderBySaleDateDescIdDesc(businessId)
                .stream()
                .filter(s -> s.getCustomerId() != null)
                .filter(s -> s.getTotalAmount().compareTo(s.getPaidAmount()) > 0)
                .toList();

        Map<Long, List<Sale>> openSalesByCustomer = new HashMap<>();
        for (Sale s : openSales) {
            openSalesByCustomer.computeIfAbsent(s.getCustomerId(), k -> new ArrayList<>()).add(s);
        }

        boolean qrConfigured = settings.getPaymentQrData() != null && !settings.getPaymentQrData().isBlank();
        int createdCount = 0;

        for (Customer customer : eligibleCustomers) {
            List<Sale> custOpenSales = openSalesByCustomer.getOrDefault(customer.getId(), List.of());
            Sale targetSale = custOpenSales.stream()
                    .sorted(Comparator.comparing(s -> s.getDueDate() != null ? s.getDueDate() : s.getSaleDate()))
                    .findFirst()
                    .orElse(null);

            long saleRefId = targetSale != null ? targetSale.getId() : 0L;
            String dedupKey = "REM:" + customer.getId() + ":" + saleRefId + ":" + today;
            if (reminderRepository.findByBusinessIdAndDedupKey(businessId, dedupKey).isPresent()) {
                continue;
            }

            String invoiceRef = targetSale != null ? targetSale.getInvoiceNumber() : "Account Balance";
            LocalDate dueDate = targetSale != null ? targetSale.getDueDate() : null;
            BigDecimal dueAmount = targetSale != null
                    ? targetSale.getTotalAmount().subtract(targetSale.getPaidAmount()).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                    : customer.getOutstandingBalance().setScale(2, RoundingMode.HALF_UP);

            String message = buildReminderMessage(business, settings, customer, invoiceRef, dueDate, dueAmount, qrConfigured);

            CustomerReminder rem = new CustomerReminder();
            rem.setBusinessId(businessId);
            rem.setCustomerId(customer.getId());
            rem.setSaleId(targetSale != null ? targetSale.getId() : null);
            rem.setAgentTaskId(agentTaskId);
            rem.setInvoiceNumber(invoiceRef);
            rem.setDueDate(dueDate);
            rem.setOutstandingAmount(dueAmount);
            rem.setMessageText(message);
            rem.setQrIncluded(qrConfigured);
            rem.setStatus("PENDING_APPROVAL");
            rem.setDeliveryChannel("NONE");
            rem.setDedupKey(dedupKey);
            reminderRepository.save(rem);
            createdCount++;
        }
        return createdCount;
    }

    @Transactional
    public void syncTaskDecision(Long businessId, Long agentTaskId, String decisionStatus) {
        List<CustomerReminder> linked = reminderRepository.findAllByBusinessIdAndAgentTaskId(businessId, agentTaskId);
        Instant now = Instant.now();
        for (CustomerReminder r : linked) {
            if ("PENDING_APPROVAL".equals(r.getStatus())) {
                r.setStatus(decisionStatus);
                if ("APPROVED".equals(decisionStatus)) {
                    r.setApprovedAt(now);
                }
                reminderRepository.save(r);
            }
        }
    }

    @Transactional
    public ReminderItemDto approveReminder(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        CustomerReminder rem = reminderRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found."));
        if (!"PENDING_APPROVAL".equals(rem.getStatus())) {
            throw new ConflictException("Only PENDING_APPROVAL reminders can be approved.");
        }
        rem.setStatus("APPROVED");
        rem.setApprovedAt(Instant.now());
        CustomerReminder saved = reminderRepository.save(rem);
        auditLogService.log(businessId, userId, "REMINDER_APPROVED", "CUSTOMER_REMINDER", saved.getId(),
                "Owner approved payment reminder for customer ID " + saved.getCustomerId());
        return loadSingleDto(saved, businessId);
    }

    @Transactional
    public ReminderItemDto dismissReminder(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        CustomerReminder rem = reminderRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found."));
        if (!"PENDING_APPROVAL".equals(rem.getStatus()) && !"APPROVED".equals(rem.getStatus()) && !"FAILED".equals(rem.getStatus())) {
            throw new ConflictException("Reminder in status " + rem.getStatus() + " cannot be cancelled.");
        }
        rem.setStatus("DISMISSED");
        CustomerReminder saved = reminderRepository.save(rem);
        auditLogService.log(businessId, userId, "REMINDER_DISMISSED", "CUSTOMER_REMINDER", saved.getId(),
                "Owner dismissed payment reminder for customer ID " + saved.getCustomerId());
        return loadSingleDto(saved, businessId);
    }

    @Transactional
    public ReminderItemDto markManuallyShared(Long id) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();
        CustomerReminder rem = reminderRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found."));
        if (!"APPROVED".equals(rem.getStatus()) && !"FAILED".equals(rem.getStatus())) {
            throw new ConflictException("Approve the reminder before marking it as manually shared.");
        }
        rem.setStatus("MANUAL_SHARED");
        rem.setDeliveryChannel("MANUAL_SHARE");
        rem.setSharedAt(Instant.now());
        CustomerReminder saved = reminderRepository.save(rem);
        auditLogService.log(businessId, userId, "REMINDER_MANUAL_SHARED", "CUSTOMER_REMINDER", saved.getId(),
                "channel=MANUAL_SHARE;status=MANUAL_SHARED");
        return loadSingleDto(saved, businessId);
    }

    @Transactional
    public ReminderItemDto sendReminder(Long id, SendReminderRequest request) {
        Long businessId = tenantContext.getCurrentBusinessId();
        Long userId = tenantContext.getCurrentUserId();

        CustomerReminder rem = reminderRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found."));

        if ("PENDING_APPROVAL".equals(rem.getStatus())) {
            throw new ConflictException("Owner approval is required before sending any customer reminder.");
        }
        if (TERMINAL_SENT_STATES.contains(rem.getStatus())) {
            throw new ConflictException("Duplicate send prevented: reminder was already " + rem.getStatus()
                    + " via " + rem.getDeliveryChannel() + ".");
        }
        if (!"APPROVED".equals(rem.getStatus()) && !"FAILED".equals(rem.getStatus())) {
            throw new ConflictException("Reminder in status " + rem.getStatus() + " cannot be sent.");
        }

        String channel = request != null && request.channel() != null
                ? request.channel().trim().toUpperCase(Locale.ROOT)
                : "";
        if (!Set.of("WHATSAPP", "SMS", "EMAIL").contains(channel)) {
            throw new BadRequestException("Channel must be WHATSAPP, SMS, or EMAIL.");
        }

        Customer customer = customerRepository.findByIdAndBusinessId(rem.getCustomerId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for reminder."));
        if (customer.isReminderOptOut()) {
            throw new ConflictException("Customer has opted out of automated payment reminders.");
        }

        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found."));
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found."));

        // Strictly use THIS business's own QR data
        Optional<QrBinary> qrBinary = SignedQrService.decodeDataUrl(
                settings.getPaymentQrData(), settings.getPaymentQrMimeType());

        int priorAttempts = (int) auditLogRepository
                .findTop100ByBusinessIdAndEntityTypeOrderByCreatedAtDescIdDesc(businessId, "CUSTOMER_REMINDER")
                .stream()
                .filter(al -> Objects.equals(al.getEntityId(), rem.getId()))
                .filter(al -> al.getAction().startsWith("REMINDER_DELIVERY_"))
                .count();
        int attemptNum = priorAttempts + 1;

        String contactOverride = request.recipientContact() != null && !request.recipientContact().isBlank()
                ? request.recipientContact().trim()
                : null;

        DeliveryResult result;
        switch (channel) {
            case "WHATSAPP" -> {
                if (!whatsAppProvider.isConfigured()) {
                    throw new BadRequestException("WhatsApp (Meta Cloud API) is NOT CONFIGURED. Set WHATSAPP_ENABLED=true, WHATSAPP_PHONE_NUMBER_ID, and WHATSAPP_ACCESS_TOKEN, or use Manual Share.");
                }
                String phone = contactOverride != null ? contactOverride : customer.getPhone();
                rem.setStatus("SENDING");
                rem.setDeliveryChannel("WHATSAPP");
                reminderRepository.save(rem);
                result = whatsAppProvider.sendReminder(phone, rem.getMessageText(), qrBinary);
            }
            case "SMS" -> {
                if (!smsProvider.isConfigured()) {
                    throw new BadRequestException("SMS Gateway is NOT CONFIGURED. Set SMS_ENABLED=true and SMS provider variables, or use Manual Share.");
                }
                String phone = contactOverride != null ? contactOverride : customer.getPhone();
                String smsBody = buildSmsReminderBody(business, settings, customer, rem);
                rem.setStatus("SENDING");
                rem.setDeliveryChannel("SMS");
                reminderRepository.save(rem);
                result = smsProvider.sendSms(phone, smsBody, rem.getDedupKey());
            }
            default -> {
                if (!smtpEmailClient.isConfigured()) {
                    throw new BadRequestException("Email (SMTP) is NOT CONFIGURED. Set MAIL_ENABLED=true, SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, and MAIL_FROM, or use Manual Share.");
                }
                String email = contactOverride != null ? contactOverride : customer.getEmail();
                String subject = String.format("Payment Reminder from %s — %s (%s %s)",
                        business.getBusinessName(), rem.getInvoiceNumber(), settings.getCurrencyCode(), rem.getOutstandingAmount());
                String htmlBody = buildReminderEmailHtml(business, settings, customer, rem, qrBinary.isPresent());
                rem.setStatus("SENDING");
                rem.setDeliveryChannel("EMAIL");
                reminderRepository.save(rem);
                result = smtpEmailClient.sendEmail(email, subject, rem.getMessageText(), htmlBody, qrBinary);
            }
        }

        if (result.success()) {
            rem.setStatus(result.providerStatus());
            rem.setDeliveryChannel(channel);
            rem.setSharedAt(Instant.now());
            rem.setQrIncluded(qrBinary.isPresent() && !"SMS".equals(channel));
            CustomerReminder saved = reminderRepository.save(rem);

            String detail = String.format("channel=%s;status=%s;msgId=%s;attempt=%d",
                    channel, result.providerStatus(),
                    result.providerMessageId() != null ? result.providerMessageId() : "",
                    attemptNum);
            String action = "SENT".equals(result.providerStatus()) ? "REMINDER_DELIVERY_SENT" : "REMINDER_DELIVERY_ACCEPTED";
            auditLogService.log(businessId, userId, action, "CUSTOMER_REMINDER", saved.getId(), truncate500(detail));
            return loadSingleDto(saved, businessId);
        } else {
            rem.setStatus("FAILED");
            rem.setDeliveryChannel(channel);
            CustomerReminder saved = reminderRepository.save(rem);

            String detail = String.format("channel=%s;status=FAILED;attempt=%d;error=%s",
                    channel, attemptNum,
                    result.errorMessage() != null ? result.errorMessage() : "Provider rejected request");
            auditLogService.log(businessId, userId, "REMINDER_DELIVERY_FAILED", "CUSTOMER_REMINDER", saved.getId(), truncate500(detail));
            return loadSingleDto(saved, businessId);
        }
    }

    private List<ChannelStatusDto> buildChannelStatuses() {
        return List.of(
                whatsAppProvider.getStatus(),
                smsProvider.getStatus(),
                smtpEmailClient.getStatus(),
                new ChannelStatusDto(
                        "MANUAL_SHARE",
                        "Manual Share & QR Download",
                        true,
                        "LOCAL_MANUAL",
                        "AVAILABLE",
                        "Always available: copy personalized reminder text, download shop QR image, and mark manually shared."
                )
        );
    }

    private String buildSmsReminderBody(
            Business business, BusinessSettings settings, Customer customer, CustomerReminder rem) {
        StringBuilder sb = new StringBuilder(rem.getMessageText());
        signedQrService.buildSignedQrUrlIfPublic(settings).ifPresent(url ->
                sb.append(" Payment QR: ").append(url));
        return sb.toString();
    }

    private String buildReminderEmailHtml(
            Business business, BusinessSettings settings, Customer customer, CustomerReminder rem, boolean hasQr) {
        StringBuilder html = new StringBuilder();
        html.append("<html><body style=\"font-family:Segoe UI,Arial,sans-serif;color:#0f172a;line-height:1.5;\">");
        html.append("<h3>Payment Reminder — ").append(escapeHtml(business.getBusinessName())).append("</h3>");
        html.append("<p>Hello ").append(escapeHtml(customer.getName())).append(",</p>");
        html.append("<p>This is a reminder for your pending balance:</p>");
        html.append("<ul>");
        html.append("<li><strong>Invoice / Reference:</strong> ").append(escapeHtml(rem.getInvoiceNumber())).append("</li>");
        if (rem.getDueDate() != null) {
            html.append("<li><strong>Due Date:</strong> ").append(rem.getDueDate()).append("</li>");
        }
        html.append("<li><strong>Outstanding Amount:</strong> ")
                .append(escapeHtml(settings.getCurrencyCode())).append(" ").append(rem.getOutstandingAmount()).append("</li>");
        if (settings.getPaymentDisplayName() != null && !settings.getPaymentDisplayName().isBlank()) {
            html.append("<li><strong>Pay To:</strong> ").append(escapeHtml(settings.getPaymentDisplayName())).append("</li>");
        }
        if (settings.getUpiId() != null && !settings.getUpiId().isBlank()) {
            html.append("<li><strong>UPI ID:</strong> ").append(escapeHtml(settings.getUpiId())).append("</li>");
        }
        html.append("</ul>");
        if (hasQr) {
            html.append("<p><strong>Scan the shop payment QR below to pay:</strong></p>");
            html.append("<p><img src=\"cid:owner-payment-qr\" alt=\"Shop Payment QR\" style=\"max-width:220px;border:1px solid #cbd5e1;padding:6px;\"/></p>");
        }
        if (settings.getPaymentInstructions() != null && !settings.getPaymentInstructions().isBlank()) {
            html.append("<p><em>Note: ").append(escapeHtml(settings.getPaymentInstructions())).append("</em></p>");
        }
        html.append("</body></html>");
        return html.toString();
    }

    private String buildReminderMessage(
            Business business,
            BusinessSettings settings,
            Customer customer,
            String invoiceRef,
            LocalDate dueDate,
            BigDecimal amount,
            boolean qrConfigured) {
        StringBuilder sb = new StringBuilder();
        sb.append("Hello ").append(customer.getName()).append(", ");
        sb.append("this is a payment reminder from ").append(business.getBusinessName()).append(". ");
        sb.append("Reference: ").append(invoiceRef);
        if (dueDate != null) {
            sb.append(" (Due: ").append(dueDate).append(")");
        }
        sb.append(". Outstanding amount: ").append(settings.getCurrencyCode()).append(" ").append(amount).append(".");
        if (settings.getPaymentDisplayName() != null && !settings.getPaymentDisplayName().isBlank()) {
            sb.append(" Pay to: ").append(settings.getPaymentDisplayName()).append(".");
        }
        if (settings.getUpiId() != null && !settings.getUpiId().isBlank()) {
            sb.append(" UPI ID: ").append(settings.getUpiId()).append(".");
        }
        if (qrConfigured) {
            sb.append(" Please scan the attached shop payment QR to complete payment.");
        }
        if (settings.getPaymentInstructions() != null && !settings.getPaymentInstructions().isBlank()) {
            sb.append(" Note: ").append(settings.getPaymentInstructions());
        }
        return sb.toString();
    }

    private ReminderItemDto loadSingleDto(CustomerReminder saved, Long businessId) {
        Customer cust = customerRepository.findByIdAndBusinessId(saved.getCustomerId(), businessId).orElse(null);
        List<AuditLog> logs = auditLogRepository
                .findTop100ByBusinessIdAndEntityTypeOrderByCreatedAtDescIdDesc(businessId, "CUSTOMER_REMINDER")
                .stream()
                .filter(al -> Objects.equals(al.getEntityId(), saved.getId()))
                .toList();
        return toDto(saved, cust, logs);
    }

    private ReminderItemDto toDto(CustomerReminder r, Customer c, List<AuditLog> logs) {
        String providerStatus = null;
        String providerMsgId = null;
        String lastError = null;
        int retryCount = 0;

        for (AuditLog al : logs) {
            if (al.getAction().startsWith("REMINDER_DELIVERY_")) {
                retryCount++;
                if (providerStatus == null && al.getDetails() != null) {
                    Map<String, String> parsed = parseDetails(al.getDetails());
                    providerStatus = parsed.get("status");
                    providerMsgId = parsed.get("msgId");
                    lastError = parsed.get("error");
                }
            }
        }

        return new ReminderItemDto(
                r.getId(),
                r.getCustomerId(),
                c != null ? c.getName() : "Customer #" + r.getCustomerId(),
                c != null ? c.getPhone() : "",
                c != null ? c.getEmail() : "",
                r.getSaleId(),
                r.getAgentTaskId(),
                r.getInvoiceNumber(),
                r.getDueDate(),
                r.getOutstandingAmount(),
                r.getMessageText(),
                r.isQrIncluded(),
                r.getStatus(),
                r.getDeliveryChannel(),
                providerStatus,
                providerMsgId != null && !providerMsgId.isBlank() ? providerMsgId : null,
                lastError != null && !lastError.isBlank() ? lastError : null,
                Math.max(0, retryCount - 1),
                r.getCreatedAt(),
                r.getApprovedAt(),
                r.getSharedAt()
        );
    }

    private Map<String, String> parseDetails(String details) {
        Map<String, String> map = new HashMap<>();
        for (String part : details.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                map.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        return map;
    }

    private String truncate500(String s) {
        return s.length() <= 500 ? s : s.substring(0, 500);
    }

    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
