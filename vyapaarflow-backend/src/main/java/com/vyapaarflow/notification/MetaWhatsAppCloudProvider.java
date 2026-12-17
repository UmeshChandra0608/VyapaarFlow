package com.vyapaarflow.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vyapaarflow.notification.NotificationDtos.ChannelStatusDto;
import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.SignedQrService.QrBinary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Meta WhatsApp Cloud API integration supporting media upload for the business owner's payment QR
 * and reminder delivery with honest provider status mapping.
 */
@Component
public class MetaWhatsAppCloudProvider {

    public static final String CHANNEL = "WHATSAPP";
    public static final String PROVIDER_NAME = "META_WHATSAPP_CLOUD";

    private final boolean enabled;
    private final String apiVersion;
    private final String phoneNumberId;
    private final String accessToken;
    private final String defaultCountryCode;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public MetaWhatsAppCloudProvider(
            @Value("${app.notifications.whatsapp.enabled:false}") boolean enabled,
            @Value("${app.notifications.whatsapp.api-version:v21.0}") String apiVersion,
            @Value("${app.notifications.whatsapp.base-url:https://graph.facebook.com}") String baseUrl,
            @Value("${app.notifications.whatsapp.phone-number-id:}") String phoneNumberId,
            @Value("${app.notifications.whatsapp.access-token:}") String accessToken,
            @Value("${app.notifications.whatsapp.default-country-code:91}") String defaultCountryCode,
            @Value("${app.notifications.whatsapp.timeout-ms:10000}") int timeoutMs,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.apiVersion = apiVersion != null && !apiVersion.isBlank() ? apiVersion.trim() : "v21.0";
        this.phoneNumberId = phoneNumberId != null ? phoneNumberId.trim() : "";
        this.accessToken = accessToken != null ? accessToken.trim() : "";
        this.defaultCountryCode = defaultCountryCode != null ? defaultCountryCode.trim() : "91";
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(timeoutMs, 5000));
        factory.setReadTimeout(timeoutMs);
        String normalizedBase = (baseUrl != null ? baseUrl : "https://graph.facebook.com").replaceAll("/+$", "");
        this.restClient = RestClient.builder()
                .baseUrl(normalizedBase)
                .requestFactory(factory)
                .build();
    }

    public boolean isConfigured() {
        return enabled && !phoneNumberId.isEmpty() && !accessToken.isEmpty();
    }

    public ChannelStatusDto getStatus() {
        boolean configured = isConfigured();
        String details = configured
                ? "Meta WhatsApp Cloud API (" + apiVersion + ") configured for Phone Number ID ending in "
                  + (phoneNumberId.length() > 4 ? phoneNumberId.substring(phoneNumberId.length() - 4) : "****") + "."
                : "Not configured. Set WHATSAPP_ENABLED=true, WHATSAPP_PHONE_NUMBER_ID, and WHATSAPP_ACCESS_TOKEN.";
        return new ChannelStatusDto(
                CHANNEL,
                "WhatsApp (Meta Cloud API)",
                configured,
                PROVIDER_NAME,
                configured ? "CONFIGURED" : "NOT_CONFIGURED",
                details
        );
    }

    public DeliveryResult sendReminder(String rawPhone, String messageText, Optional<QrBinary> qrImage) {
        if (!isConfigured()) {
            return new DeliveryResult(false, false, CHANNEL, "NOT_CONFIGURED", null,
                    "WhatsApp provider is not configured.");
        }
        String normalizedPhone = PhoneAndEmailValidator.normalizePhoneDigits(rawPhone, defaultCountryCode);

        try {
            Map<String, Object> messageBody;
            if (qrImage.isPresent()) {
                String mediaId = uploadMedia(qrImage.get());
                messageBody = Map.of(
                        "messaging_product", "whatsapp",
                        "recipient_type", "individual",
                        "to", normalizedPhone,
                        "type", "image",
                        "image", Map.of(
                                "id", mediaId,
                                "caption", truncateCaption(messageText)
                        )
                );
            } else {
                messageBody = Map.of(
                        "messaging_product", "whatsapp",
                        "recipient_type", "individual",
                        "to", normalizedPhone,
                        "type", "text",
                        "text", Map.of("body", messageText)
                );
            }

            String rawResponse = restClient.post()
                    .uri("/{ver}/{phoneId}/messages", apiVersion, phoneNumberId)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(messageBody)
                    .retrieve()
                    .body(String.class);

            return parseMessageResponse(rawResponse);
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            boolean retryable = code >= 500 || code == 429;
            return new DeliveryResult(false, retryable, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("Meta API HTTP " + code + ": " + ex.getResponseBodyAsString()));
        } catch (ResourceAccessException ex) {
            return new DeliveryResult(false, true, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("WhatsApp request timed out or unreachable: " + ex.getMessage()));
        } catch (Exception ex) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("WhatsApp delivery error: " + ex.getMessage()));
        }
    }

    private String uploadMedia(QrBinary qr) throws Exception {
        String ext = switch (qr.mimeType()) {
            case "image/jpeg" -> "jpg";
            case "image/webp" -> "webp";
            default -> "png";
        };
        ByteArrayResource resource = new ByteArrayResource(qr.bytes()) {
            @Override
            public String getFilename() {
                return "payment-qr." + ext;
            }
        };
        MultiValueMap<String, Object> multipart = new LinkedMultiValueMap<>();
        multipart.add("messaging_product", "whatsapp");
        multipart.add("type", qr.mimeType());
        multipart.add("file", resource);

        String raw = restClient.post()
                .uri("/{ver}/{phoneId}/media", apiVersion, phoneNumberId)
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipart)
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(raw != null ? raw : "{}");
        String mediaId = root.path("id").asText("").trim();
        if (mediaId.isEmpty()) {
            throw new IllegalStateException("Meta media upload returned no media ID.");
        }
        return mediaId;
    }

    private DeliveryResult parseMessageResponse(String raw) throws Exception {
        if (raw == null || raw.isBlank()) {
            return new DeliveryResult(false, true, CHANNEL, "UNKNOWN", null, "Empty response from Meta WhatsApp API.");
        }
        JsonNode root = objectMapper.readTree(raw);
        JsonNode msgNode = root.path("messages").isArray() && !root.path("messages").isEmpty()
                ? root.path("messages").get(0)
                : null;
        if (msgNode == null || msgNode.path("id").asText("").isBlank()) {
            String errMsg = root.path("error").path("message").asText("Provider did not confirm a message ID.");
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError(errMsg));
        }
        String messageId = msgNode.path("id").asText();
        String providerStatus = mapProviderStatus(msgNode.path("message_status").asText("accepted"));
        return new DeliveryResult(true, false, CHANNEL, providerStatus, messageId, null);
    }

    public static String mapProviderStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) return "UNKNOWN";
        return switch (rawStatus.trim().toLowerCase(Locale.ROOT)) {
            case "accepted", "queued" -> "ACCEPTED";
            case "sent" -> "SENT";
            case "delivered" -> "DELIVERED";
            case "read" -> "READ";
            case "failed", "undelivered" -> "FAILED";
            default -> "UNKNOWN";
        };
    }

    private String truncateCaption(String text) {
        if (text == null) return "";
        return text.length() <= 1000 ? text : text.substring(0, 997) + "...";
    }
}
