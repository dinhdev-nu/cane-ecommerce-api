package vn.cane.worker;

import jakarta.activation.DataHandler;
import jakarta.annotation.PreDestroy;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/** SMTP capture is an actual local SMTP roundtrip; Telegram mock is clearly tagged capture data. */
@Component
@Profile("worker & !api")
@ConditionalOnProperty(name = "cane.notifications.enabled", havingValue = "true")
public final class ConfiguredNotificationProvider implements NotificationProvider {
    private static final Pattern INLINE_PNG =
            Pattern.compile("<img(?=\\s)[^<>]*?\\ssrc=\"cid:([a-z0-9-]+\\.png)@cane\"");

    private final String host, username, password, from, fromName, telegramMode, botToken;
    private final InternetAddress replyTo;
    private final InternetAddress feedbackTo;
    private final int port;
    private final boolean live;
    private final Path capture;
    private final JsonMapper json;
    private final java.util.concurrent.ScheduledExecutorService deadlines = Executors.newScheduledThreadPool(4);
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public ConfiguredNotificationProvider(
            @Value("${cane.environment}") String environment,
            @Value("${cane.notifications.smtp-mode:capture}") String smtpMode,
            @Value("${cane.notifications.smtp-host:127.0.0.1}") String host,
            @Value("${cane.notifications.smtp-port:1025}") int port,
            @Value("${cane.notifications.smtp-username:}") String username,
            @Value("${cane.notifications.smtp-password:}") String password,
            @Value("${cane.notifications.from:dev@cane.invalid}") String from,
            @Value("${cane.notifications.from-name:CANE dev}") String fromName,
            @Value("${cane.notifications.reply-to:}") String replyTo,
            @Value("${cane.notifications.feedback-to:}") String feedbackTo,
            @Value("${cane.notifications.telegram-mode:mock}") String telegramMode,
            @Value("${cane.notifications.telegram-token:}") String botToken,
            @Value("${cane.notifications.capture-directory:}") String captureDirectory,
            JsonMapper json) {
        boolean local = java.util.Set.of("local", "test", "dev").contains(environment);
        if (!java.util.Set.of("capture", "live").contains(smtpMode)
                || !java.util.Set.of("mock", "live").contains(telegramMode)
                || port < 1
                || port > 65535) throw new IllegalStateException("Notification transport configuration invalid");
        live = smtpMode.equals("live");
        if ((!live || telegramMode.equals("mock")) && !local)
            throw new IllegalStateException("Mock notifications prohibited in this environment");
        if (!live && !java.util.Set.of("127.0.0.1", "localhost", "::1").contains(host))
            throw new IllegalStateException("SMTP capture requires a loopback server");
        if (live && (host.isBlank() || from.endsWith(".invalid")))
            throw new IllegalStateException("Live SMTP configuration incomplete");
        if (telegramMode.equals("live") && !botToken.matches("[0-9]+:[A-Za-z0-9_-]+"))
            throw new IllegalStateException("Telegram configuration incomplete");
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
        this.from = from;
        this.fromName = fromName;
        this.replyTo = parseMailbox(replyTo, "Reply-To");
        this.feedbackTo = parseMailbox(feedbackTo, "feedback Return-Path");
        this.telegramMode = telegramMode;
        this.botToken = botToken;
        this.json = json;
        if (telegramMode.equals("mock")) {
            if (captureDirectory.isBlank()) throw new IllegalStateException("External mock capture directory required");
            capture = Path.of(captureDirectory).toAbsolutePath().normalize();
            if (capture.startsWith(Path.of("").toAbsolutePath().normalize()))
                throw new IllegalStateException("Mock capture must be outside the code repository");
        } else capture = null;
    }

    private static InternetAddress parseMailbox(String mailbox, String field) {
        if (mailbox.isBlank()) return null;
        try {
            var address = new InternetAddress(mailbox.strip(), true);
            address.validate();
            if (!address.isGroup() && address.getPersonal() == null) return address;
        } catch (AddressException invalid) {
            // The configured mailbox does not belong in startup logs.
        }
        throw new IllegalStateException("Notification " + field + " must be a single mailbox");
    }

    @Override
    public void send(OutboxLease lease, NotificationRenderer.Rendered message) throws Exception {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Provider inside transaction");
        switch (lease.channel()) {
            case "email" -> smtp(lease, message);
            case "telegram" -> telegram(lease, message);
            default -> throw new IllegalStateException("Unsupported notification channel");
        }
    }

    private void smtp(OutboxLease lease, NotificationRenderer.Rendered content) throws Exception {
        var props = new Properties();
        props.setProperty("mail.smtp.host", host);
        props.setProperty("mail.smtp.port", Integer.toString(port));
        props.setProperty("mail.smtp.connectiontimeout", "5000");
        props.setProperty("mail.smtp.timeout", "10000");
        props.setProperty("mail.smtp.writetimeout", "10000");
        props.setProperty("mail.smtp.auth", Boolean.toString(!username.isBlank()));
        props.setProperty("mail.smtp.starttls.enable", Boolean.toString(live));
        props.setProperty("mail.smtp.starttls.required", Boolean.toString(live));
        props.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        if (feedbackTo != null) props.setProperty("mail.smtp.from", feedbackTo.getAddress());
        try (var sockets = new SmtpDeadlineSockets(deadlines, Duration.ofSeconds(30))) {
            props.put("mail.smtp.socketFactory", sockets);
            props.setProperty("mail.smtp.socketFactory.fallback", "false");
            var session = Session.getInstance(props);
            var message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            if (replyTo != null) message.setReplyTo(new InternetAddress[] {replyTo});
            if (feedbackTo != null) message.setHeader("Return-Path", "<" + feedbackTo.getAddress() + ">");
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(lease.recipient(), true));
            message.setSubject(content.subject(), StandardCharsets.UTF_8.name());
            var parts = new MimeMultipart("alternative");
            var plain = new MimeBodyPart();
            plain.setText(content.text(), StandardCharsets.UTF_8.name());
            parts.addBodyPart(plain);
            parts.addBodyPart(htmlPart(content.html()));
            message.setContent(parts);
            message.saveChanges();
            // SMTP has no exactly-once API; a stable Message-ID is diagnostic/dedup assistance only.
            message.setHeader("Message-ID", "<" + lease.id() + "@notifications.cane.invalid>");
            try (Transport transport = session.getTransport("smtp")) {
                try {
                    transport.connect(
                            host, port, username.isBlank() ? null : username, username.isBlank() ? null : password);
                    if (sockets.expired()) throw new java.util.concurrent.TimeoutException();
                    transport.sendMessage(message, message.getAllRecipients());
                    if (sockets.expired()) throw new java.util.concurrent.TimeoutException();
                } catch (Exception failure) {
                    if (sockets.expired()) throw new java.util.concurrent.TimeoutException();
                    throw failure;
                }
            }
        }
    }

    private static MimeBodyPart htmlPart(String markup) throws MessagingException, IOException {
        var html = new MimeBodyPart();
        html.setText(markup, StandardCharsets.UTF_8.name(), "html");
        var images = INLINE_PNG
                .matcher(markup)
                .results()
                .map(match -> match.group(1))
                .distinct()
                .toList();
        if (images.isEmpty()) return html;

        // Group only the HTML alternative with its referenced classpath images.
        var related = new MimeMultipart("related");
        related.addBodyPart(html);
        for (String name : images) {
            var png = new ClassPathResource("mail/images/" + name).getContentAsByteArray();
            var image = new MimeBodyPart();
            image.setDataHandler(new DataHandler(new ByteArrayDataSource(png, "image/png")));
            image.setDisposition(Part.INLINE);
            image.setContentID("<" + name + "@cane>");
            related.addBodyPart(image);
        }
        var part = new MimeBodyPart();
        part.setContent(related);
        part.setHeader("Content-Type", related.getContentType() + "; type=\"text/html\"");
        return part;
    }

    private void telegram(OutboxLease lease, NotificationRenderer.Rendered content) throws Exception {
        String text = content.text();
        var body = json.createObjectNode().put("chat_id", lease.recipient());
        if (content.telegramButtonUrl() != null) {
            // Never truncate formatted text in the middle of an entity or tag.
            body.put("parse_mode", "HTML");
            body.putObject("reply_markup")
                    .putArray("inline_keyboard")
                    .addArray()
                    .addObject()
                    .put("text", "Mở danh sách đơn hàng")
                    .put("url", content.telegramButtonUrl());
        } else if (text.codePointCount(0, text.length()) > 4000) {
            text = text.substring(0, text.offsetByCodePoints(0, 4000));
        }
        body.put("text", text).putObject("link_preview_options").put("is_disabled", true);
        if (telegramMode.equals("mock")) {
            Files.createDirectories(capture);
            body.put("mock", true).put("outboxId", lease.id().toString()).put("attempt", lease.attempts());
            Files.writeString(
                    capture.resolve(lease.id() + "-" + lease.attempts() + ".telegram.json"),
                    json.writeValueAsString(body),
                    StandardCharsets.UTF_8);
            return;
        }
        var request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + botToken + "/sendMessage"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200
                || !json.readTree(response.body()).path("ok").asBoolean(false))
            throw new IllegalStateException("Telegram provider rejected message");
    }

    @PreDestroy
    void close() {
        deadlines.shutdownNow();
        http.close();
    }
}
