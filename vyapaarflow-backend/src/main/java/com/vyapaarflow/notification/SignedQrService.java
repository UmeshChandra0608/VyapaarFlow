package com.vyapaarflow.notification;

import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Generates and verifies short-lived HMAC-SHA256 signed URLs for a business's saved QR image
 * so external channels (e.g. SMS) can reference a controlled URL without exposing filesystem paths
 * or allowing cross-tenant enumeration.
 */
@Service
public class SignedQrService {

    private static final long DEFAULT_TTL_SECONDS = 72L * 3600L;

    private final SecretKeySpec hmacKey;
    private final BusinessSettingsRepository settingsRepository;
    private final String publicBaseUrl;

    public SignedQrService(
            @Value("${app.security.jwt.secret}") String secret,
            @Value("${app.public-base-url:}") String publicBaseUrl,
            BusinessSettingsRepository settingsRepository) {
        try {
            byte[] keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest(("qr-url:" + secret.trim()).getBytes(StandardCharsets.UTF_8));
            this.hmacKey = new SecretKeySpec(keyBytes, "HmacSHA256");
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to initialize SignedQrService", ex);
        }
        this.publicBaseUrl = publicBaseUrl != null ? publicBaseUrl.trim().replaceAll("/+$", "") : "";
        this.settingsRepository = settingsRepository;
    }

    public boolean hasPublicBaseUrl() {
        return publicBaseUrl.startsWith("http://") || publicBaseUrl.startsWith("https://");
    }

    public Optional<String> buildSignedQrUrlIfPublic(BusinessSettings settings) {
        if (!hasPublicBaseUrl() || settings == null || settings.getPaymentQrData() == null
                || settings.getPaymentQrData().isBlank() || settings.getPaymentQrUpdatedAt() == null) {
            return Optional.empty();
        }
        long exp = Instant.now().plusSeconds(DEFAULT_TTL_SECONDS).getEpochSecond();
        String sig = sign(settings.getBusinessId(), exp, settings.getPaymentQrUpdatedAt().toEpochMilli());
        return Optional.of(String.format("%s/api/public/qr/%d?exp=%d&sig=%s",
                publicBaseUrl, settings.getBusinessId(), exp, sig));
    }

    public Optional<QrBinary> resolveVerifiedQr(Long businessId, long expEpochSeconds, String sig) {
        if (businessId == null || sig == null || sig.isBlank()) {
            return Optional.empty();
        }
        if (Instant.now().getEpochSecond() > expEpochSeconds) {
            return Optional.empty();
        }
        Optional<BusinessSettings> opt = settingsRepository.findByBusinessId(businessId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        BusinessSettings settings = opt.get();
        if (settings.getPaymentQrData() == null || settings.getPaymentQrData().isBlank()
                || settings.getPaymentQrUpdatedAt() == null) {
            return Optional.empty();
        }
        String expectedSig = sign(businessId, expEpochSeconds, settings.getPaymentQrUpdatedAt().toEpochMilli());
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                sig.trim().getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        return decodeDataUrl(settings.getPaymentQrData(), settings.getPaymentQrMimeType());
    }

    public static Optional<QrBinary> decodeDataUrl(String dataUrl, String fallbackMime) {
        if (dataUrl == null || dataUrl.isBlank()) return Optional.empty();
        int comma = dataUrl.indexOf(',');
        String base64 = comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl;
        String mime = fallbackMime != null && !fallbackMime.isBlank() ? fallbackMime : "image/png";
        if (comma > 5 && dataUrl.startsWith("data:")) {
            int semi = dataUrl.indexOf(';', 5);
            if (semi > 5) {
                mime = dataUrl.substring(5, semi);
            }
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            return bytes.length > 0 ? Optional.of(new QrBinary(mime, bytes)) : Optional.empty();
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private String sign(Long businessId, long exp, long qrUpdatedAtMillis) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(hmacKey);
            byte[] raw = mac.doFinal((businessId + ":" + exp + ":" + qrUpdatedAtMillis).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign QR token", ex);
        }
    }

    public record QrBinary(String mimeType, byte[] bytes) {}
}
