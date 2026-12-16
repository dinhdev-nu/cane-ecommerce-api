package vn.cane.worker;

import static org.assertj.core.api.Assertions.*;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.MimeMessage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

class ConfiguredNotificationProviderTest {
    @TempDir
    Path directory;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private record CapturedMessage(String mailFrom, String data) {}

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void smtpCaptureReceivesMimeAndStableMessageIdAndTelegramMockNeverCallsNetwork(
            boolean configured, boolean withImages) throws Exception {
        String replyTo = configured ? "support@example.invalid" : "";
        String feedbackTo = configured ? "feedback@example.invalid" : "";
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                var executor = Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(5000);
            var capture = executor.submit(() -> {
                try (var socket = server.accept();
                        var reader = new BufferedReader(
                                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                        var writer = new PrintWriter(
                                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {
                    socket.setSoTimeout(5000);
                    writer.print("220 mock.local ESMTP\r\n");
                    writer.flush();
                    var data = new StringBuilder();
                    String mailFrom = null;
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("MAIL FROM:")) mailFrom = line;
                        if (line.equals("DATA")) {
                            writer.print("354 End with dot\r\n");
                            writer.flush();
                            while ((line = reader.readLine()) != null && !line.equals("."))
                                data.append(line.startsWith("..") ? line.substring(1) : line)
                                        .append("\r\n");
                            writer.print("250 captured\r\n");
                            writer.flush();
                        } else if (line.equals("QUIT")) {
                            writer.print("221 bye\r\n");
                            writer.flush();
                            break;
                        } else {
                            writer.print("250 mock.local\r\n");
                            writer.flush();
                        }
                    }
                    return new CapturedMessage(mailFrom, data.toString());
                }
            });
            var provider = new ConfiguredNotificationProvider(
                    "local",
                    "capture",
                    "127.0.0.1",
                    server.getLocalPort(),
                    "",
                    "",
                    "dev@cane.invalid",
                    "Cane Shop",
                    replyTo,
                    feedbackTo,
                    "mock",
                    "",
                    directory.toString(),
                    JSON);
            var id = UUID.randomUUID();
            var lease = new OutboxLease(
                    id,
                    "order_placed",
                    UUID.randomUUID(),
                    null,
                    UUID.randomUUID(),
                    "email",
                    "guest@example.invalid",
                    1,
                    Instant.now());
            String markup = "<p>Xin chào bạn.</p>";
            if (withImages) {
                markup += """
                        <img src="cid:cane.png@cane" alt="CANE">
                        <img alt="" src="cid:don-da-huy.png@cane">
                        <img src="cid:cane.png@cane" alt="">
                        <img data-src="cid:ignored.png@cane" alt="">
                        <img src="cid:../outside.png@cane" alt="">
                        <p>cid:ignored.png@cane</p>""";
            }
            var message = new NotificationRenderer.Rendered(
                    "Cane Shop đã nhận đơn", "Xin chào bạn.\nHỗ trợ: MOCK", markup, null, 0);
            try {
                provider.send(lease, message);
                var captured = capture.get(5, TimeUnit.SECONDS);
                assertThat(captured.mailFrom())
                        .isEqualTo("MAIL FROM:<" + (configured ? feedbackTo : "dev@cane.invalid") + ">");
                var mime = new MimeMessage(
                        Session.getInstance(new java.util.Properties()),
                        new ByteArrayInputStream(captured.data().getBytes(StandardCharsets.UTF_8)));
                assertThat(mime.getSubject()).isEqualTo(message.subject());
                assertThat(mime.getMessageID()).isEqualTo("<" + id + "@notifications.cane.invalid>");
                assertThat(mime.getHeader("Reply-To", null)).isEqualTo(replyTo.isEmpty() ? null : replyTo);
                assertThat(mime.getHeader("Return-Path", null))
                        .isEqualTo(feedbackTo.isEmpty() ? null : "<" + feedbackTo + ">");
                assertThat(mime.isMimeType("multipart/alternative")).isTrue();
                var parts = (Multipart) mime.getContent();
                assertThat(parts.getCount()).isEqualTo(2);
                assertThat(parts.getBodyPart(0).isMimeType("text/plain")).isTrue();
                assertThat(parts.getBodyPart(0).getContent().toString().replace("\r\n", "\n"))
                        .isEqualTo(message.text());
                Part html = parts.getBodyPart(1);
                if (withImages) {
                    assertThat(html.isMimeType("multipart/related")).isTrue();
                    assertThat(new ContentType(html.getContentType()).getParameter("type"))
                            .isEqualTo("text/html");
                    var related = (Multipart) html.getContent();
                    assertThat(related.getCount()).isEqualTo(3);
                    assertInlinePng(related.getBodyPart(1), "cane.png");
                    assertInlinePng(related.getBodyPart(2), "don-da-huy.png");
                    html = related.getBodyPart(0);
                }
                assertThat(html.isMimeType("text/html")).isTrue();
                assertThat(html.getContent().toString().replace("\r\n", "\n")).isEqualTo(markup);
                var telegram = new OutboxLease(
                        UUID.randomUUID(),
                        "owner_alert",
                        lease.orderId(),
                        null,
                        lease.eventId(),
                        "telegram",
                        "12345678",
                        1,
                        Instant.now());
                provider.send(telegram, message);
                var mock = JSON.readTree(Files.readString(directory.resolve(telegram.id() + "-1.telegram.json")));
                assertThat(mock.path("mock").asBoolean()).isTrue();
                assertThat(mock.path("text").asString()).isEqualTo(message.text());
                assertThat(mock.has("parse_mode")).isFalse();
                assertThat(mock.has("reply_markup")).isFalse();
            } finally {
                provider.close();
            }
        }
    }

    @Test
    void telegramMockCapturesTheFormattedMessageAndAdminButton() throws Exception {
        var provider = new ConfiguredNotificationProvider(
                "test",
                "capture",
                "127.0.0.1",
                1025,
                "",
                "",
                "dev@cane.invalid",
                "CANE",
                "",
                "",
                "mock",
                "",
                directory.toString(),
                JSON);
        var lease = new OutboxLease(
                UUID.randomUUID(),
                "owner_alert",
                null,
                null,
                UUID.randomUUID(),
                "telegram",
                "12345678",
                1,
                Instant.now());
        var event = new JdbcOutboxQueue.Event(
                null,
                null,
                "notification_exhausted",
                null,
                JSON.createObjectNode().put("failedOutboxId", UUID.randomUUID().toString()),
                lease.lockedAt());
        var source = new NotificationSourceLoader.Source(event, null, null, Map.of(), false);
        var renderer = new NotificationRenderer(null, Clock.systemUTC(), "https://shop.example.invalid/", "vi");
        try {
            provider.send(lease, renderer.render(lease, source));
            var json = JSON.readTree(Files.readString(directory.resolve(lease.id() + "-1.telegram.json")));
            assertThat(json.path("chat_id").asString()).isEqualTo("12345678");
            assertThat(json.path("parse_mode").asString()).isEqualTo("HTML");
            assertThat(json.path("text").asString()).contains("<b>", "Lỗi gửi").doesNotContain("{{", "#t=");
            assertThat(json.at("/link_preview_options/is_disabled").asBoolean()).isTrue();
            assertThat(json.at("/reply_markup/inline_keyboard/0/0/url").asString())
                    .isEqualTo("https://shop.example.invalid/admin/orders");
        } finally {
            provider.close();
        }
    }

    private static void assertInlinePng(Part image, String name) throws Exception {
        assertThat(image.isMimeType("image/png")).isTrue();
        assertThat(image.getDisposition()).isEqualTo(Part.INLINE);
        assertThat(image.getHeader("Content-ID")).containsExactly("<" + name + "@cane>");
        try (var stream = image.getInputStream()) {
            assertThat(stream.readAllBytes())
                    .isEqualTo(new ClassPathResource("mail/images/" + name).getContentAsByteArray());
        }
    }
}
