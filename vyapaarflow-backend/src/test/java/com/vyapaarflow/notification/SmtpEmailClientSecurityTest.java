package com.vyapaarflow.notification;

import com.vyapaarflow.notification.NotificationDtos.DeliveryResult;
import com.vyapaarflow.notification.SignedQrService.QrBinary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.*;
import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SmtpEmailClientSecurityTest {

    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    private static final char[] STORE_PASS = "changeit".toCharArray();

    @TempDir
    Path tempDir;

    @Test
    void startTlsNegotiatesSecurelyAndDeliversInlineQr() throws Exception {
        SSLContext sslCtx = createSslContextForSan("localhost-starttls.p12", "DNS:localhost,IP:127.0.0.1");
        List<String> commands = new CopyOnWriteArrayList<>();
        AtomicReference<String> capturedMime = new AtomicReference<>();

        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread t = startStartTlsMockServer(server, sslCtx, true, commands, capturedMime);

            SmtpEmailClient client = new SmtpEmailClient(
                    true,
                    "localhost",
                    server.getLocalPort(),
                    "mailer",
                    "app-pass",
                    "billing@vyapaarflow.test",
                    "STARTTLS",
                    5000,
                    sslCtx.getSocketFactory());

            assertTrue(client.isConfigured());
            String html = "<p>Please scan <img src=\"cid:owner-payment-qr\"/></p>";
            DeliveryResult res = client.sendEmail(
                    "customer@example.com",
                    "Invoice INV-500",
                    "Please pay INR 500",
                    html,
                    Optional.of(new QrBinary("image/png", PNG_BYTES)));

            t.join(4000);
            assertTrue(res.success(), "Expected STARTTLS delivery to succeed, got: " + res.errorMessage());
            assertEquals("SENT", res.providerStatus());
            assertTrue(commands.contains("STARTTLS"));
            assertNotNull(capturedMime.get());
            assertTrue(capturedMime.get().contains("Content-ID: <owner-payment-qr>"));
        }
    }

    @Test
    void startTlsFailsClosedWhenServerOmitsStartTlsCapability() throws Exception {
        SSLContext sslCtx = createSslContextForSan("localhost-missing.p12", "DNS:localhost,IP:127.0.0.1");
        List<String> commands = new CopyOnWriteArrayList<>();
        AtomicReference<String> capturedMime = new AtomicReference<>();

        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread t = startStartTlsMockServer(server, sslCtx, false, commands, capturedMime);

            SmtpEmailClient client = new SmtpEmailClient(
                    true,
                    "localhost",
                    server.getLocalPort(),
                    "mailer",
                    "secret-should-not-cross-wire",
                    "billing@vyapaarflow.test",
                    "STARTTLS",
                    5000,
                    sslCtx.getSocketFactory());

            DeliveryResult res = client.sendEmail(
                    "customer@example.com",
                    "Invoice INV-501",
                    "Secret reminder body",
                    "<p>Secret reminder body</p>",
                    Optional.empty());

            t.join(4000);
            assertFalse(res.success());
            assertFalse(res.retryable());
            assertEquals("FAILED", res.providerStatus());
            assertTrue(res.errorMessage().contains("STARTTLS"));
            assertNull(capturedMime.get(), "No MIME data must ever be transmitted without STARTTLS");
            assertEquals(List.of("EHLO vyapaarflow.local"), commands,
                    "Must refuse AUTH/MAIL FROM/DATA fallback when STARTTLS is missing");
        }
    }

    @Test
    void implicitSslVerifiesMatchingHostnameAndRejectsHostnameMismatch() throws Exception {
        SSLContext validCtx = createSslContextForSan("ssl-valid.p12", "DNS:localhost,IP:127.0.0.1");
        SSLContext mismatchCtx = createSslContextForSan("ssl-mismatch.p12", "DNS:wrong-host.invalid");

        // 1. Valid hostname (localhost matches SAN DNS:localhost) -> SENT
        AtomicReference<String> delivered = new AtomicReference<>();
        try (SSLServerSocket sslServer = (SSLServerSocket) validCtx.getServerSocketFactory()
                .createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread okThread = startPlainOrSslSmtpLoop(sslServer, delivered);

            SmtpEmailClient validClient = new SmtpEmailClient(
                    true, "localhost", sslServer.getLocalPort(), "", "",
                    "billing@vyapaarflow.test", "SSL", 5000, validCtx.getSocketFactory());

            DeliveryResult ok = validClient.sendEmail(
                    "buyer@example.com", "Payment Due", "Please pay", "<p>Please pay</p>",
                    Optional.of(new QrBinary("image/png", PNG_BYTES)));

            okThread.join(4000);
            assertTrue(ok.success(), "Valid implicit SSL cert must succeed: " + ok.errorMessage());
            assertEquals("SENT", ok.providerStatus());
            assertNotNull(delivered.get());
            assertTrue(delivered.get().contains("Content-ID: <owner-payment-qr>"));
        }

        // 2. Trusted CA cert with wrong SAN hostname (DNS:wrong-host.invalid while connecting to localhost) -> REJECTED
        AtomicReference<String> leaked = new AtomicReference<>();
        try (SSLServerSocket mismatchServer = (SSLServerSocket) mismatchCtx.getServerSocketFactory()
                .createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread failThread = startPlainOrSslSmtpLoop(mismatchServer, leaked);

            SmtpEmailClient mismatchClient = new SmtpEmailClient(
                    true, "localhost", mismatchServer.getLocalPort(), "mailer", "secret",
                    "billing@vyapaarflow.test", "SSL", 5000, mismatchCtx.getSocketFactory());

            DeliveryResult rejected = mismatchClient.sendEmail(
                    "buyer@example.com", "Payment Due", "Sensitive body", "<p>Sensitive body</p>", Optional.empty());

            failThread.join(4000);
            assertFalse(rejected.success());
            assertEquals("FAILED", rejected.providerStatus());
            assertNull(leaked.get(), "No SMTP commands or body may traverse a hostname-mismatched TLS socket");
        }
    }

    @Test
    void startTlsAlsoRejectsInvalidTlsHostname() throws Exception {
        SSLContext mismatchCtx = createSslContextForSan("starttls-mismatch.p12", "DNS:other-mail.invalid");
        List<String> preTlsCommands = new CopyOnWriteArrayList<>();
        AtomicReference<String> capturedMime = new AtomicReference<>();

        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread t = startStartTlsMockServer(server, mismatchCtx, true, preTlsCommands, capturedMime);

            SmtpEmailClient client = new SmtpEmailClient(
                    true, "localhost", server.getLocalPort(), "mailer", "secret",
                    "billing@vyapaarflow.test", "STARTTLS", 5000, mismatchCtx.getSocketFactory());

            DeliveryResult res = client.sendEmail(
                    "buyer@example.com", "Sub", "Body", "<p>Body</p>", Optional.empty());

            t.join(4000);
            assertFalse(res.success());
            assertEquals("FAILED", res.providerStatus());
            assertNull(capturedMime.get());
        }
    }

    @Test
    void rejectsMailFromWithCrLfInjectionOrInvalidSyntax() {
        List<String> invalidSenders = List.of(
                "billing@vyapaarflow.test\r\nBcc: attacker@evil.com",
                "billing@vyapaarflow.test\nSubject: Hijacked",
                "billing@vyapaarflow.test\r",
                "not-an-email-address",
                "bad <sender@vyapaarflow.test>"
        );

        for (String sender : invalidSenders) {
            SmtpEmailClient client = new SmtpEmailClient(
                    true, "127.0.0.1", 2525, "", "", sender, "NONE", 3000, null);
            assertFalse(client.isConfigured(), "Invalid MAIL_FROM must mark SMTP not configured");
            assertEquals("NOT_CONFIGURED", client.getStatus().statusLabel());

            DeliveryResult res = client.sendEmail(
                    "buyer@example.com", "Subject", "Body", "<p>Body</p>", Optional.empty());
            assertFalse(res.success());
            assertEquals("FAILED", res.providerStatus());
            assertTrue(res.errorMessage().contains("MAIL_FROM"));
        }
    }

    private Thread startStartTlsMockServer(
            ServerSocket server,
            SSLContext sslCtx,
            boolean advertiseStartTls,
            List<String> commands,
            AtomicReference<String> capturedMime) {
        Thread thread = new Thread(() -> {
            try (Socket plain = server.accept()) {
                plain.setSoTimeout(4000);
                BufferedReader in = new BufferedReader(new InputStreamReader(plain.getInputStream(), StandardCharsets.US_ASCII));
                OutputStream out = plain.getOutputStream();
                out.write("220 localhost ESMTP Ready\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();

                String line;
                while ((line = in.readLine()) != null) {
                    commands.add(line);
                    String upper = line.toUpperCase(Locale.ROOT);
                    if (upper.startsWith("EHLO")) {
                        if (advertiseStartTls) {
                            out.write("250-localhost\r\n250 STARTTLS\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else {
                            out.write("250-localhost\r\n250 AUTH PLAIN\r\n".getBytes(StandardCharsets.US_ASCII));
                        }
                        out.flush();
                    } else if ("STARTTLS".equals(upper)) {
                        out.write("220 2.0.0 Ready to start TLS\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        try (SSLSocket tls = (SSLSocket) sslCtx.getSocketFactory()
                                .createSocket(plain, null, plain.getPort(), true)) {
                            tls.setUseClientMode(false);
                            tls.startHandshake();
                            runAuthenticatedSmtpSession(tls, capturedMime);
                        }
                        return;
                    } else {
                        out.write("250 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                    }
                }
            } catch (Exception ignored) {
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private Thread startPlainOrSslSmtpLoop(ServerSocket server, AtomicReference<String> capturedMime) {
        Thread thread = new Thread(() -> {
            try (Socket client = server.accept()) {
                client.setSoTimeout(4000);
                if (client instanceof SSLSocket ssl) {
                    ssl.startHandshake();
                }
                client.getOutputStream().write("220 localhost ESMTP SSL Ready\r\n".getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();
                runAuthenticatedSmtpSession(client, capturedMime);
            } catch (Exception ignored) {
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void runAuthenticatedSmtpSession(Socket socket, AtomicReference<String> capturedMime) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        OutputStream out = socket.getOutputStream();
        String line;
        boolean inData = false;
        StringBuilder data = new StringBuilder();
        while ((line = in.readLine()) != null) {
            if (inData) {
                if (".".equals(line)) {
                    inData = false;
                    capturedMime.set(data.toString());
                    out.write("250 2.0.0 Queued\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                } else {
                    data.append(line).append('\n');
                }
                continue;
            }
            String upper = line.toUpperCase(Locale.ROOT);
            if (upper.startsWith("EHLO")) {
                out.write("250-localhost\r\n250 AUTH PLAIN\r\n".getBytes(StandardCharsets.US_ASCII));
            } else if (upper.startsWith("AUTH")) {
                out.write("235 Authentication succeeded\r\n".getBytes(StandardCharsets.US_ASCII));
            } else if (upper.startsWith("MAIL FROM") || upper.startsWith("RCPT TO")) {
                out.write("250 OK\r\n".getBytes(StandardCharsets.US_ASCII));
            } else if ("DATA".equals(upper)) {
                inData = true;
                out.write("354 End data\r\n".getBytes(StandardCharsets.US_ASCII));
            } else if ("QUIT".equals(upper)) {
                out.write("221 Bye\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            } else {
                out.write("250 OK\r\n".getBytes(StandardCharsets.US_ASCII));
            }
            out.flush();
        }
    }

    private SSLContext createSslContextForSan(String fileName, String sanExt) throws Exception {
        Path ksPath = tempDir.resolve(fileName);
        String keytoolName = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
                ? "keytool.exe"
                : "keytool";
        String keytoolBin = Path.of(System.getProperty("java.home"), "bin", keytoolName).toString();

        Process proc = new ProcessBuilder(
                keytoolBin,
                "-genkeypair",
                "-alias", "smtp-test",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-storetype", "PKCS12",
                "-keystore", ksPath.toString(),
                "-storepass", new String(STORE_PASS),
                "-keypass", new String(STORE_PASS),
                "-dname", "CN=test-smtp, O=VyapaarFlow",
                "-ext", "SAN=" + sanExt,
                "-validity", "7"
        ).redirectErrorStream(true).start();

        int exit = proc.waitFor();
        if (exit != 0) {
            String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IllegalStateException("keytool failed (" + exit + "): " + out);
        }

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream is = java.nio.file.Files.newInputStream(ksPath)) {
            ks.load(is, STORE_PASS);
        }

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, STORE_PASS);

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);

        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return ctx;
    }
}
