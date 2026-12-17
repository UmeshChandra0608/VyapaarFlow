package com.vyapaarflow.service;

import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.SmtpEmailClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Configurable SMTP password-reset delivery adapter, kept strictly separate from customer reminders.
 * Never hardcodes credentials and never logs reset tokens or passwords.
 */
@Service
public class PasswordResetEmailService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetEmailService.class);

    private final SmtpEmailClient smtpEmailClient;
    private final String publicBaseUrl;

    public PasswordResetEmailService(
            SmtpEmailClient smtpEmailClient,
            @Value("${app.public-base-url:}") String publicBaseUrl) {
        this.smtpEmailClient = smtpEmailClient;
        this.publicBaseUrl = publicBaseUrl != null ? publicBaseUrl.trim().replaceAll("/+$", "") : "";
    }

    public boolean isConfigured() {
        return smtpEmailClient.isConfigured();
    }

    /**
     * Attempts delivery only when SMTP settings are explicitly configured.
     * Returns true only when SMTP confirms acceptance; never logs raw tokens.
     */
    public boolean sendResetEmail(String recipientEmail, String rawResetToken, int ttlMinutes) {
        if (!isConfigured()) {
            log.info("Password reset email skipped: SMTP delivery is not configured.");
            return false;
        }
        String linkLine = !publicBaseUrl.isEmpty()
                ? "Reset link: " + publicBaseUrl + "/?resetToken=" + rawResetToken
                : "Use this single-use reset token on the VyapaarFlow Reset Password screen: " + rawResetToken;
        String plainBody = "VyapaarFlow Password Reset\n\n"
                + "A password reset was requested for your account. This token expires in " + ttlMinutes + " minutes.\n\n"
                + linkLine + "\n\n"
                + "If you did not request this, you can safely ignore this email.";
        String htmlBody = "<html><body style=\"font-family:sans-serif;color:#0f172a;\">"
                + "<h3>VyapaarFlow Password Reset</h3>"
                + "<p>A password reset was requested for your account. This token is single-use and expires in <strong>"
                + ttlMinutes + " minutes</strong>.</p>"
                + "<p>" + (!publicBaseUrl.isEmpty()
                        ? "<a href=\"" + publicBaseUrl + "/?resetToken=" + rawResetToken + "\">Reset Password</a>"
                        : "Reset Token: <code>" + rawResetToken + "</code>") + "</p>"
                + "<p style=\"color:#64748b;font-size:12px;\">If you did not request this change, please ignore this email.</p>"
                + "</body></html>";

        DeliveryResult result = smtpEmailClient.sendEmail(
                recipientEmail,
                "VyapaarFlow — Password Reset Request",
                plainBody,
                htmlBody,
                Optional.empty()
        );
        return result.success();
    }
}
