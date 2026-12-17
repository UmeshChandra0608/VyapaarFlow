package com.vyapaarflow.notification;

import com.vyapaarflow.notification.NotificationDtos.ChannelStatusDto;
import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.SignedQrService.QrBinary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Dependency-free RFC 5321/3207/4954/2046 SMTP transport client supporting plain SMTP,
 * STARTTLS, SMTPS (SSL), AUTH LOGIN/PLAIN, HTML + plain-text bodies, and inline QR image attachments.
 * Never logs credentials, tokens, or message bodies.
 */
@Component
public class SmtpEmailClient {

    public static final String CHANNEL = "EMAIL";
    private static final Set<String> VALID_TLS_MODES = Set.of("STARTTLS", "SSL", "NONE");
    private static final Logger log = LoggerFactory.getLogger(SmtpEmailClient.class);

    private final boolean enabled;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String rawFromAddress;
    private final String fromAddress;
    private final String tlsMode; // STARTTLS, SSL, NONE
    private final int timeoutMs;
    private final SSLSocketFactory sslSocketFactory;

    @Autowired
    public SmtpEmailClient(
            @Value("${app.mail.enabled:false}") boolean enabled,
            @Value("${app.mail.smtp.host:}") String host,
            @Value("${app.mail.smtp.port:587}") int port,
            @Value("${app.mail.smtp.username:}") String username,
            @Value("${app.mail.smtp.password:}") String password,
            @Value("${app.mail.from:}") String fromAddress,
            @Value("${app.mail.tls-mode:STARTTLS}") String tlsMode,
            @Value("${app.mail.timeout-ms:10000}") int timeoutMs) {
        this(enabled, host, port, username, password, fromAddress, tlsMode, timeoutMs,
                (SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    SmtpEmailClient(
            boolean enabled,
            String host,
            int port,
            String username,
            String password,
            String fromAddress,
            String tlsMode,
            int timeoutMs,
            SSLSocketFactory sslSocketFactory) {
        this.enabled = enabled;
        this.host = host != null ? host.trim() : "";
        this.port = port;
        this.username = username != null ? username.trim() : "";
        this.password = password != null ? password : "";
        this.rawFromAddress = fromAddress != null ? fromAddress : "";
        this.fromAddress = fromAddress != null ? fromAddress.trim() : "";
        this.tlsMode = tlsMode != null ? tlsMode.trim().toUpperCase(Locale.ROOT) : "STARTTLS";
        this.timeoutMs = Math.max(2000, timeoutMs);
        this.sslSocketFactory = sslSocketFactory != null ? sslSocketFactory : (SSLSocketFactory) SSLSocketFactory.getDefault();
    }

    public boolean isFromAddressValid() {
        return PhoneAndEmailValidator.isValidEmailNoCrLf(rawFromAddress);
    }

    public boolean isConfigured() {
        return enabled && !host.isEmpty() && port > 0
                && VALID_TLS_MODES.contains(tlsMode)
                && isFromAddressValid();
    }

    public ChannelStatusDto getStatus() {
        boolean configured = isConfigured();
        String details;
        if (configured) {
            details = String.format("SMTP configured (%s:%d, TLS=%s, sender=%s).", host, port, tlsMode, fromAddress);
        } else if (enabled && !rawFromAddress.isEmpty() && !isFromAddressValid()) {
            details = "Invalid MAIL_FROM configuration: sender address contains illegal characters or invalid email syntax.";
        } else if (enabled && !VALID_TLS_MODES.contains(tlsMode)) {
            details = "Invalid MAIL_TLS_MODE configuration: must be STARTTLS, SSL, or NONE.";
        } else {
            details = "Not configured. Set MAIL_ENABLED=true, SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, and MAIL_FROM.";
        }
        return new ChannelStatusDto(
                CHANNEL,
                "Email (SMTP)",
                configured,
                "SMTP",
                configured ? "CONFIGURED" : "NOT_CONFIGURED",
                details
        );
    }

    public DeliveryResult sendEmail(
            String rawRecipient,
            String subject,
            String plainTextBody,
            String htmlBody,
            Optional<QrBinary> inlineQr) {
        if (enabled && !rawFromAddress.isBlank() && !isFromAddressValid()) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    "Configured sender email address (MAIL_FROM) is invalid or contains prohibited CR/LF characters.");
        }
        if (enabled && !VALID_TLS_MODES.contains(tlsMode)) {
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    "Unsupported SMTP TLS mode; expected STARTTLS, SSL, or NONE.");
        }
        if (!isConfigured()) {
            return new DeliveryResult(false, false, CHANNEL, "NOT_CONFIGURED", null,
                    "SMTP email delivery is not configured.");
        }
        String recipient = PhoneAndEmailValidator.normalizeEmail(rawRecipient);
        String messageId = "<vf-" + UUID.randomUUID() + "@" + host.replaceAll("[^A-Za-z0-9.\\-]", "localhost") + ">";

        try (Socket socket = openConnectedSocket()) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            expectCode(reader, 220);
            sendCmd(writer, "EHLO vyapaarflow.local");
            String ehloResp = expectCode(reader, 250);

            if ("STARTTLS".equals(tlsMode)) {
                if (!advertisesStartTls(ehloResp)) {
                    throw new SSLException("SMTP server did not advertise STARTTLS; refusing unencrypted fallback in STARTTLS mode.");
                }
                sendCmd(writer, "STARTTLS");
                expectCode(reader, 220);
                try (SSLSocket sslSocket = (SSLSocket) sslSocketFactory.createSocket(socket, host, port, true)) {
                    sslSocket.setSoTimeout(timeoutMs);
                    enableHostnameVerification(sslSocket);
                    sslSocket.startHandshake();
                    BufferedReader tlsReader = new BufferedReader(new InputStreamReader(sslSocket.getInputStream(), StandardCharsets.US_ASCII));
                    BufferedWriter tlsWriter = new BufferedWriter(new OutputStreamWriter(sslSocket.getOutputStream(), StandardCharsets.UTF_8));
                    sendCmd(tlsWriter, "EHLO vyapaarflow.local");
                    ehloResp = expectCode(tlsReader, 250);
                    executeSmtpTransaction(tlsReader, tlsWriter, ehloResp, recipient, subject, plainTextBody, htmlBody, inlineQr, messageId);
                }
                return new DeliveryResult(true, false, CHANNEL, "SENT", messageId, null);
            }

            executeSmtpTransaction(reader, writer, ehloResp, recipient, subject, plainTextBody, htmlBody, inlineQr, messageId);
            return new DeliveryResult(true, false, CHANNEL, "SENT", messageId, null);
        } catch (SSLException ex) {
            log.warn("SMTP TLS security check failed for host {}: {}", host, ex.getClass().getSimpleName());
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMTP TLS/STARTTLS error: " + ex.getMessage()));
        } catch (IOException ex) {
            log.warn("SMTP delivery failed to host {}: {}", host, ex.getClass().getSimpleName());
            return new DeliveryResult(false, true, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMTP connection/transfer error: " + ex.getMessage()));
        } catch (Exception ex) {
            log.warn("SMTP delivery rejected by server {}: {}", host, ex.getClass().getSimpleName());
            return new DeliveryResult(false, false, CHANNEL, "FAILED", null,
                    PhoneAndEmailValidator.sanitizeError("SMTP error: " + ex.getMessage()));
        }
    }

    private Socket openConnectedSocket() throws IOException {
        if ("SSL".equals(tlsMode)) {
            SSLSocket ssl = (SSLSocket) sslSocketFactory.createSocket();
            ssl.connect(new InetSocketAddress(host, port), timeoutMs);
            ssl.setSoTimeout(timeoutMs);
            enableHostnameVerification(ssl);
            ssl.startHandshake();
            return ssl;
        }
        Socket plain = new Socket();
        plain.connect(new InetSocketAddress(host, port), timeoutMs);
        plain.setSoTimeout(timeoutMs);
        return plain;
    }

    static boolean advertisesStartTls(String ehloResponse) {
        if (ehloResponse == null || ehloResponse.isBlank()) {
            return false;
        }
        String[] lines = ehloResponse.split("\\r?\\n");
        for (String line : lines) {
            if (line.length() < 4) continue;
            String capability = line.substring(4).trim().toUpperCase(Locale.ROOT);
            if ("STARTTLS".equals(capability)) {
                return true;
            }
        }
        return false;
    }

    private static void enableHostnameVerification(SSLSocket sslSocket) {
        SSLParameters params = sslSocket.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        sslSocket.setSSLParameters(params);
    }

    private void executeSmtpTransaction(
            BufferedReader reader,
            BufferedWriter writer,
            String ehloResp,
            String recipient,
            String subject,
            String plainTextBody,
            String htmlBody,
            Optional<QrBinary> inlineQr,
            String messageId) throws IOException {

        if (!username.isEmpty() && !password.isEmpty()) {
            if (ehloResp.toUpperCase(Locale.ROOT).contains("PLAIN")) {
                String token = Base64.getEncoder().encodeToString(
                        ("\0" + username + "\0" + password).getBytes(StandardCharsets.UTF_8));
                sendCmd(writer, "AUTH PLAIN " + token);
                expectCode(reader, 235);
            } else {
                sendCmd(writer, "AUTH LOGIN");
                expectCode(reader, 334);
                sendCmd(writer, Base64.getEncoder().encodeToString(username.getBytes(StandardCharsets.UTF_8)));
                expectCode(reader, 334);
                sendCmd(writer, Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8)));
                expectCode(reader, 235);
            }
        }

        sendCmd(writer, "MAIL FROM:<" + fromAddress + ">");
        expectCode(reader, 250);
        sendCmd(writer, "RCPT TO:<" + recipient + ">");
        expectCode(reader, 250);
        sendCmd(writer, "DATA");
        expectCode(reader, 354);

        String mimePayload = buildMimeMessage(recipient, subject, plainTextBody, htmlBody, inlineQr, messageId);
        writer.write(mimePayload);
        writer.write("\r\n.\r\n");
        writer.flush();
        expectCode(reader, 250);

        sendCmd(writer, "QUIT");
        try {
            reader.readLine();
        } catch (IOException ignored) {
        }
    }

    private String buildMimeMessage(
            String recipient,
            String subject,
            String plainTextBody,
            String htmlBody,
            Optional<QrBinary> inlineQr,
            String messageId) {
        String relatedBoundary = "vf_rel_" + UUID.randomUUID().toString().replace("-", "");
        String altBoundary = "vf_alt_" + UUID.randomUUID().toString().replace("-", "");

        StringBuilder sb = new StringBuilder();
        sb.append("From: ").append(fromAddress).append("\r\n");
        sb.append("To: ").append(recipient).append("\r\n");
        sb.append("Subject: ").append(subject.replaceAll("[\\r\\n]+", " ")).append("\r\n");
        sb.append("Message-ID: ").append(messageId).append("\r\n");
        sb.append("MIME-Version: 1.0\r\n");
        sb.append("Content-Type: multipart/related; boundary=\"").append(relatedBoundary).append("\"\r\n\r\n");

        sb.append("--").append(relatedBoundary).append("\r\n");
        sb.append("Content-Type: multipart/alternative; boundary=\"").append(altBoundary).append("\"\r\n\r\n");

        sb.append("--").append(altBoundary).append("\r\n");
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n");
        sb.append("Content-Transfer-Encoding: base64\r\n\r\n");
        sb.append(chunkBase64(plainTextBody.getBytes(StandardCharsets.UTF_8))).append("\r\n");

        sb.append("--").append(altBoundary).append("\r\n");
        sb.append("Content-Type: text/html; charset=UTF-8\r\n");
        sb.append("Content-Transfer-Encoding: base64\r\n\r\n");
        sb.append(chunkBase64(htmlBody.getBytes(StandardCharsets.UTF_8))).append("\r\n");

        sb.append("--").append(altBoundary).append("--\r\n");

        if (inlineQr.isPresent()) {
            QrBinary qr = inlineQr.get();
            String ext = switch (qr.mimeType()) {
                case "image/jpeg" -> "jpg";
                case "image/webp" -> "webp";
                default -> "png";
            };
            sb.append("--").append(relatedBoundary).append("\r\n");
            sb.append("Content-Type: ").append(qr.mimeType()).append("; name=\"payment-qr.").append(ext).append("\"\r\n");
            sb.append("Content-Transfer-Encoding: base64\r\n");
            sb.append("Content-ID: <owner-payment-qr>\r\n");
            sb.append("Content-Disposition: inline; filename=\"payment-qr.").append(ext).append("\"\r\n\r\n");
            sb.append(chunkBase64(qr.bytes())).append("\r\n");
        }

        sb.append("--").append(relatedBoundary).append("--\r\n");
        return dotStuff(sb.toString());
    }

    private String chunkBase64(byte[] bytes) {
        return Base64.getMimeEncoder(76, new byte[]{'\r', '\n'}).encodeToString(bytes);
    }

    private String dotStuff(String raw) {
        return raw.replace("\r\n.", "\r\n..");
    }

    private void sendCmd(BufferedWriter writer, String cmd) throws IOException {
        writer.write(cmd);
        writer.write("\r\n");
        writer.flush();
    }

    private String expectCode(BufferedReader reader, int expectedCode) throws IOException {
        StringBuilder full = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            full.append(line).append('\n');
            if (line.length() < 4 || line.charAt(3) != '-') {
                break;
            }
        }
        if (line == null || line.length() < 3) {
            throw new IOException("Unexpected EOF from SMTP server");
        }
        int code;
        try {
            code = Integer.parseInt(line.substring(0, 3));
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid SMTP status line: " + line);
        }
        if (code != expectedCode) {
            throw new IllegalStateException("SMTP server returned " + code + " (expected " + expectedCode + "): " + line);
        }
        return full.toString();
    }
}
