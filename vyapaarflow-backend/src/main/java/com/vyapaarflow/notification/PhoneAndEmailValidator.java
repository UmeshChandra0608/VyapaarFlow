package com.vyapaarflow.notification;

import com.vyapaarflow.exception.BadRequestException;

import java.util.regex.Pattern;

public final class PhoneAndEmailValidator {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    private PhoneAndEmailValidator() {}

    /**
     * Normalizes a phone number into digits suitable for E.164 providers (without leading '+').
     * 10-digit local numbers are prefixed with defaultCountryCode (e.g. 91).
     */
    public static String normalizePhoneDigits(String rawPhone, String defaultCountryCode) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new BadRequestException("Destination phone number is required.");
        }
        String digits = rawPhone.replaceAll("[^0-9]", "");
        if (digits.startsWith("0") && digits.length() == 11) {
            digits = digits.substring(1);
        }
        if (digits.length() == 10) {
            String cc = defaultCountryCode != null ? defaultCountryCode.replaceAll("[^0-9]", "") : "91";
            digits = (cc.isEmpty() ? "91" : cc) + digits;
        }
        if (digits.length() < 11 || digits.length() > 15) {
            throw new BadRequestException("Enter a valid phone number (10 local digits or E.164 format).");
        }
        return digits;
    }

    public static String normalizeEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()
                || rawEmail.indexOf('\r') >= 0 || rawEmail.indexOf('\n') >= 0 || rawEmail.indexOf('\0') >= 0) {
            throw new BadRequestException("Destination email address is required.");
        }
        String trimmed = rawEmail.trim();
        if (!EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("Enter a valid destination email address.");
        }
        return trimmed;
    }

    public static boolean isValidEmailNoCrLf(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()
                || rawEmail.indexOf('\r') >= 0 || rawEmail.indexOf('\n') >= 0 || rawEmail.indexOf('\0') >= 0) {
            return false;
        }
        return EMAIL_PATTERN.matcher(rawEmail.trim()).matches();
    }

    public static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) return "Unknown provider error";
        String cleaned = raw.replaceAll("[\\r\\n]+", " ").trim();
        return cleaned.length() > 220 ? cleaned.substring(0, 220) : cleaned;
    }
}
