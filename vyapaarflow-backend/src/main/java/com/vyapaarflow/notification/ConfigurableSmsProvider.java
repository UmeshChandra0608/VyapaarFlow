package com.vyapaarflow.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.notification.NotificationDtos.ChannelStatusDto;
import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * Configurable SMS provider supporting Twilio REST API or an authenticated HTTP SMS webhook.
 * Does not assume SMS supports image attachments; optionally includes a signed public QR URL
 * only when APP_PUBLIC_BASE_URL is configured.
 */
@Component
public class ConfigurableSmsProvider {

    public static final String CHANNEL = "SMS";

    private final boolean enabled;
    private final String providerName;
    private final String accountSid;
    private final String authToken;
    private final String fromNumber;
    private final String twilioBaseUrl;
    private final String webhookUrl;
    private final String apiKey;
    private final String defaultCountryCode;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public ConfigurableSmsProvider(
            @Value("${app.notifications.sms.enabled:false}") boolean enabled,
            @Value("${app.notifications.sms.provider-name:UNCONFIGURED}") String providerName,
            @Value("${app.notifications.sms.account-sid:}") String accountSid,
            @Value("${app.notifications.sms.auth-token:}") String authToken,
            @Value("${app.notifications.sms.from-number:}") String fromNumber,
            @Value("${app.notifications.sms.twilio-base-url:https://api.twilio.com}") String twilioBaseUrl,
            @Value("${app.notifications.sms.webhook-url:}") String webhookUrl,
            @Value("${app.notifications.sms.api-key:}") String apiKey,
            @Value("${app.notifications.sms.default-country-code:91}") String defaultCountryCode,
            @Value("${app.notifications.sms.timeout-ms:10000}") int timeoutMs,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.providerName = providerName != null ? providerName.trim().toUpperCase(Locale.ROOT) : "UNCONFIGURED";
        this.accountSid = accountSid != null ? accountSid.trim() : "";
        this.authToken = authToken != null ? authToken.trim() : "";
        this.fromNumber = fromNumber != null ? fromNumber.trim() : "";
        this.twilioBaseUrl = (twilioBaseUrl != null ? twilioBaseUrl : "https://api.twilio.com").replaceAll("/+$", "");
        this.webhookUrl = webhookUrl != null ? webhookUrl.trim() : "";
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.defaultCountryCode = defaultCountryCode != null ? defaultCountryCode.trim() : "91";
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(timeoutMs, 5000));
        factory.setReadTimeout(timeoutMs);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        if (!enabled) return false;
        if ("TWILIO".equals(providerName)) {
            return !accountSid.isEmpty() && !authToken.isEmpty() && !fromNumber.isEmpty();
        }
        if ("WEBHOOK".equals(providerName)) {
            return webhookUrl.startsWith("http://") || webhookUrl.startsWith("https://");
        }
        return false;
    }

    public ChannelStatusDto getStatus() {
        boolean configured = isConfigured();
        String details = configured
                ? "SMS gateway configured via " + providerName + " (text + optional signed QR link; SMS does not attach images)."
                : "Not configured. Set SMS_ENABLED=true and configure TWILIO or WEBHOOK SMS environment variables.";
        return new ChannelStatusDto(
                CHANNEL,
                "SMS Gateway",
                configured,
                configured ? providerName : "UNCONFIGURED",
                configured ? "CONFIGURED" : "NOT_CONFIGURED",
                details
        );
    }

    public DeliveryResult sendSms(String rawPhone, String bodyText, String referenceId) {
        if (!isConfigured()) {
            return new DeliveryResult(false, false, CHANNEL, "NOT_CONFIGURED", null,
                    "SMS provider is not configured.");
        }
        String e164 = "+" + PhoneAndEmailValidator.normalizePhoneDigits(rawPhone, defaultCountryCode);
        try {
            if ("TWILIO".equals(providerName)) {
                return sendViaTwilio(e164, bodyText);
            }
            return sendViaWebhook(e164, bodyText, referenceId);
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            boolean retryable = code >= 500 || code == 429;
            return new DeliveryResult(false, retryable, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMS provider HTTP " + code + ": " + ex.getResponseBodyAsString()));
        } catch (ResourceAccessException ex) {
            return new DeliveryResult(false, true, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMS provider timed out or unreachable: " + ex.getMessage()));
        } catch (Exception ex) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMS delivery error: " + ex.getMessage()));
        }
    }

    private DeliveryResult sendViaTwilio(String toE164, String bodyText) throws Exception {
        String basicAuth = Base64.getEncoder()
                .encodeToString((accountSid + ":" + authToken).getBytes(StandardCharsets.UTF_8));
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", toE164);
        form.add("From", fromNumber);
        form.add("Body", bodyText);

        String raw = restClient.post()
                .uri(twilioBaseUrl + "/2010-04-01/Accounts/" + accountSid + "/Messages.json")
                .header("Authorization", "Basic " + basicAuth)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(raw != null ? raw : "{}");
        String sid = root.path("sid").asText("").trim();
        if (sid.isEmpty()) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError(root.path("message").asText("Twilio did not return a message SID.")));
        }
        String status = MetaWhatsAppCloudProvider.mapProviderStatus(root.path("status").asText("queued"));
        return new DeliveryResult(true, false, CHANNEL, status, sid, null);
    }

    private DeliveryResult sendViaWebhook(String toE164, String bodyText, String referenceId) throws Exception {
        RestClient.RequestBodySpec spec = restClient.post()
                .uri(webhookUrl)
                .contentType(MediaType.APPLICATION_JSON);
        if (!apiKey.isEmpty()) {
            spec = spec.header("Authorization", "Bearer " + apiKey);
        }
        String raw = spec.body(Map.of(
                        "to", toE164,
                        "from", fromNumber,
                        "body", bodyText,
                        "reference", referenceId != null ? referenceId : ""
                ))
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(raw != null ? raw : "{}");
        String msgId = root.path("messageId").asText(root.path("id").asText("")).trim();
        if (msgId.isEmpty()) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    "SMS gateway did not confirm a message ID.");
        }
        String status = MetaWhatsAppCloudProvider.mapProviderStatus(root.path("status").asText("accepted"));
        return new DeliveryResult(true, false, CHANNEL, status, msgId, null);
    }
}
