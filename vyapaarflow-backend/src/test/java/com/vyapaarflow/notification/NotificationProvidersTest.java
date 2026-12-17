package com.vyapaarflow.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.vyapaarflow.entity.BusinessSettings;
import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.SignedQrService.QrBinary;
import com.vyapaarflow.repository.BusinessSettingsRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class NotificationProvidersTest {

    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void whatsAppProviderUploadsQrMediaAndHandlesSuccessAndFailures() throws Exception {
        // Missing credentials check
        MetaWhatsAppCloudProvider unconfigured = new MetaWhatsAppCloudProvider(
                false, "v21.0", "https://graph.facebook.com", "", "", "91", 5000, objectMapper);
        assertFalse(unconfigured.isConfigured());
        DeliveryResult notCfg = unconfigured.sendReminder("9876543210", "Pay please", Optional.empty());
        assertFalse(notCfg.success());
        assertEquals("NOT_CONFIGURED", notCfg.providerStatus());

        AtomicReference<String> mediaRequestBody = new AtomicReference<>();
        AtomicReference<String> messageRequestBody = new AtomicReference<>();
        AtomicReference<String> authHeaderSeen = new AtomicReference<>();
        AtomicReference<Integer> messageStatusCode = new AtomicReference<>(200);
        AtomicReference<String> messageResponseJson = new AtomicReference<>(
                "{\"messages\":[{\"id\":\"wamid.test.100\",\"message_status\":\"accepted\"}]}");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v21.0/123456/media", exchange -> {
            authHeaderSeen.set(exchange.getRequestHeaders().getFirst("Authorization"));
            mediaRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            byte[] resp = "{\"id\":\"media-qr-99\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.createContext("/v21.0/123456/messages", exchange -> {
            messageRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = messageResponseJson.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(messageStatusCode.get(), resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            MetaWhatsAppCloudProvider provider = new MetaWhatsAppCloudProvider(
                    true, "v21.0", baseUrl, "123456", "test-wa-token", "91", 5000, objectMapper);
            assertTrue(provider.isConfigured());
            assertEquals("CONFIGURED", provider.getStatus().statusLabel());

            DeliveryResult okWithQr = provider.sendReminder(
                    "9876543210",
                    "Hello Customer, pay Rs 500",
                    Optional.of(new QrBinary("image/png", PNG_BYTES)));

            assertTrue(okWithQr.success());
            assertEquals("ACCEPTED", okWithQr.providerStatus());
            assertEquals("wamid.test.100", okWithQr.providerMessageId());
            assertEquals("Bearer test-wa-token", authHeaderSeen.get());
            assertNotNull(mediaRequestBody.get());
            assertTrue(mediaRequestBody.get().contains("payment-qr.png"));
            assertTrue(messageRequestBody.get().contains("\"media-qr-99\""));
            assertTrue(messageRequestBody.get().contains("\"919876543210\""));
            assertTrue(messageRequestBody.get().contains("\"type\":\"image\""));

            // Retryable 500 error does not falsely report SENT
            messageStatusCode.set(500);
            messageResponseJson.set("{\"error\":{\"message\":\"Meta temporary outage\"}}");
            DeliveryResult serverErr = provider.sendReminder("9876543210", "Retry msg", Optional.empty());
            assertFalse(serverErr.success());
            assertTrue(serverErr.retryable());
            assertEquals("FAILED", serverErr.providerStatus());

            // Non-retryable 400 error
            messageStatusCode.set(400);
            messageResponseJson.set("{\"error\":{\"message\":\"Invalid recipient\"}}");
            DeliveryResult clientErr = provider.sendReminder("9876543210", "Bad req", Optional.empty());
            assertFalse(clientErr.success());
            assertFalse(clientErr.retryable());
            assertEquals("FAILED", clientErr.providerStatus());

            assertEquals("DELIVERED", MetaWhatsAppCloudProvider.mapProviderStatus("delivered"));
            assertEquals("READ", MetaWhatsAppCloudProvider.mapProviderStatus("read"));
            assertEquals("SENT", MetaWhatsAppCloudProvider.mapProviderStatus("sent"));
            assertEquals("UNKNOWN", MetaWhatsAppCloudProvider.mapProviderStatus("weird_state"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void smsProviderSupportsTwilioWebhookAndFailureStates() throws Exception {
        ConfigurableSmsProvider disabled = new ConfigurableSmsProvider(
                false, "UNCONFIGURED", "", "", "", "", "", "", "91", 5000, objectMapper);
        assertFalse(disabled.isConfigured());
        assertEquals("NOT_CONFIGURED", disabled.sendSms("9876543210", "hi", "r1").providerStatus());

        AtomicReference<String> twilioBody = new AtomicReference<>();
        AtomicReference<String> webhookBody = new AtomicReference<>();
        AtomicReference<String> webhookAuth = new AtomicReference<>();
        AtomicReference<Integer> webhookStatus = new AtomicReference<>(200);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/2010-04-01/Accounts/AC_TEST/Messages.json", exchange -> {
            twilioBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"sid\":\"SM999\",\"status\":\"queued\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(201, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.createContext("/sms-webhook", exchange -> {
            webhookAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            webhookBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = (webhookStatus.get() == 200
                    ? "{\"messageId\":\"wh-77\",\"status\":\"sent\"}"
                    : "{\"error\":\"Gateway overloaded\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(webhookStatus.get(), resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            ConfigurableSmsProvider twilio = new ConfigurableSmsProvider(
                    true, "TWILIO", "AC_TEST", "secret-tok", "+15550001111",
                    baseUrl, "", "", "91", 5000, objectMapper);
            assertTrue(twilio.isConfigured());
            DeliveryResult twOk = twilio.sendSms("9876501234", "Pay Rs 400", "REM-1");
            assertTrue(twOk.success());
            assertEquals("ACCEPTED", twOk.providerStatus());
            assertEquals("SM999", twOk.providerMessageId());
            assertTrue(twilioBody.get().contains("%2B919876501234"));

            ConfigurableSmsProvider webhook = new ConfigurableSmsProvider(
                    true, "WEBHOOK", "", "", "VYAPAAR",
                    "", baseUrl + "/sms-webhook", "api-key-123", "91", 5000, objectMapper);
            DeliveryResult hookOk = webhook.sendSms("9876501234", "Pay Rs 400 QR link", "REM-2");
            assertTrue(hookOk.success());
            assertEquals("SENT", hookOk.providerStatus());
            assertEquals("wh-77", hookOk.providerMessageId());
            assertEquals("Bearer api-key-123", webhookAuth.get());
            assertTrue(webhookBody.get().contains("+919876501234"));

            webhookStatus.set(503);
            DeliveryResult hookFail = webhook.sendSms("9876501234", "Pay Rs 400", "REM-3");
            assertFalse(hookFail.success());
            assertTrue(hookFail.retryable());
            assertEquals("FAILED", hookFail.providerStatus());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void smtpEmailClientDeliversInlineQrMimeMessageAndHandlesFailures() throws Exception {
        SmtpEmailClient unconfigured = new SmtpEmailClient(false, "", 587, "", "", "", "STARTTLS", 5000);
        assertFalse(unconfigured.isConfigured());
        assertEquals("NOT_CONFIGURED", unconfigured.sendEmail("a@b.com", "Sub", "Txt", null, Optional.empty()).providerStatus());

        AtomicReference<String> capturedMime = new AtomicReference<>();
        AtomicReference<Boolean> rejectRcpt = new AtomicReference<>(false);

        try (ServerSocket smtpSocket = new ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread serverThread = new Thread(() -> {
                for (int i = 0; i < 2; i++) {
                    try (Socket client = smtpSocket.accept();
                         BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                         OutputStream out = client.getOutputStream()) {
                        out.write("220 localhost ESMTP VyapaarTest\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        String line;
                        StringBuilder data = new StringBuilder();
                        boolean inData = false;
                        while ((line = in.readLine()) != null) {
                            if (inData) {
                                if (".".equals(line)) {
                                    inData = false;
                                    capturedMime.set(data.toString());
                                    out.write("250 2.0.0 Queued\r\n".getBytes(StandardCharsets.US_ASCII));
                                    out.flush();
                                } else {
                                    data.append(line).append("\n");
                                }
                                continue;
                            }
                            String upper = line.toUpperCase(java.util.Locale.ROOT);
                            if (upper.startsWith("EHLO")) {
                                out.write("250-localhost\r\n250 AUTH PLAIN\r\n".getBytes(StandardCharsets.US_ASCII));
                            } else if (upper.startsWith("AUTH") || upper.startsWith("MAIL FROM")) {
                                out.write("250 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                            } else if (upper.startsWith("RCPT TO")) {
                                if (rejectRcpt.get()) {
                                    out.write("550 5.1.1 Mailbox unavailable\r\n".getBytes(StandardCharsets.US_ASCII));
                                } else {
                                    out.write("250 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                                }
                            } else if (upper.equals("DATA")) {
                                inData = true;
                                out.write("354 End data with <CR><LF>.<CR><LF>\r\n".getBytes(StandardCharsets.US_ASCII));
                            } else if (upper.equals("QUIT")) {
                                out.write("221 Bye\r\n".getBytes(StandardCharsets.US_ASCII));
                                out.flush();
                                break;
                            }
                            out.flush();
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
            serverThread.setDaemon(true);
            serverThread.start();

            SmtpEmailClient smtp = new SmtpEmailClient(
                    true, "127.0.0.1", smtpSocket.getLocalPort(), "", "", "noreply@vyapaarflow.test", "NONE", 5000);
            assertTrue(smtp.isConfigured());

            String htmlBody = "<p>Pay <img src=\"cid:owner-payment-qr\"/></p>";
            DeliveryResult ok = smtp.sendEmail(
                    "buyer@example.com",
                    "Payment Reminder INV-1",
                    "Please pay Rs 250",
                    htmlBody,
                    Optional.of(new QrBinary("image/png", PNG_BYTES)));
            assertTrue(ok.success());
            assertEquals("SENT", ok.providerStatus());
            assertNotNull(ok.providerMessageId());
            assertNotNull(capturedMime.get());
            assertTrue(capturedMime.get().contains("Content-ID: <owner-payment-qr>"));
            assertTrue(capturedMime.get().contains(
                    Base64.getEncoder().encodeToString(htmlBody.getBytes(StandardCharsets.UTF_8))));

            rejectRcpt.set(true);
            DeliveryResult failed = smtp.sendEmail(
                    "missing@example.com", "Payment Reminder", "Body", "<p>Body</p>", Optional.empty());
            assertFalse(failed.success());
            assertEquals("FAILED", failed.providerStatus());
            serverThread.join(2000);
        }
    }

    @Test
    void signedQrServiceEnforcesSignatureExpiryAndTenantIsolation() {
        BusinessSettingsRepository repo = Mockito.mock(BusinessSettingsRepository.class);
        SignedQrService service = new SignedQrService(
                "unit-test-hmac-secret-at-least-32-chars",
                "https://shop.vyapaarflow.test",
                repo);

        BusinessSettings biz1 = new BusinessSettings();
        biz1.setBusinessId(101L);
        biz1.setPaymentQrMimeType("image/png");
        biz1.setPaymentQrData("data:image/png;base64," + Base64.getEncoder().encodeToString(PNG_BYTES));
        Instant now = Instant.now();
        biz1.setPaymentQrUpdatedAt(now);

        Mockito.when(repo.findByBusinessId(101L)).thenReturn(Optional.of(biz1));
        Mockito.when(repo.findByBusinessId(202L)).thenReturn(Optional.empty());

        String url = service.buildSignedQrUrlIfPublic(biz1).orElseThrow();
        String expPart = url.substring(url.indexOf("exp=") + 4, url.indexOf("&sig="));
        String sigPart = url.substring(url.indexOf("&sig=") + 5);
        long exp = Long.parseLong(expPart);

        Optional<QrBinary> resolved = service.resolveVerifiedQr(101L, exp, sigPart);
        assertTrue(resolved.isPresent());
        assertArrayEquals(PNG_BYTES, resolved.get().bytes());

        // Cross-tenant attempt using biz1 signature against biz2 ID must fail
        assertTrue(service.resolveVerifiedQr(202L, exp, sigPart).isEmpty());
        // Expired link rejected
        assertTrue(service.resolveVerifiedQr(101L, 1000L, sigPart).isEmpty());
        // Tampered signature rejected
        assertTrue(service.resolveVerifiedQr(101L, exp, "tampered" + sigPart).isEmpty());
    }
}
