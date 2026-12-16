package vn.cane.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import vn.cane.fixture.LinkTestKeys;
import vn.cane.orders.application.GuestOrderRepository;
import vn.cane.orders.application.GuestOrderView;
import vn.cane.orders.application.NotificationOrderReader;
import vn.cane.orders.infrastructure.security.HmacOrderLinkTokens;
import vn.cane.orders.infrastructure.security.LinkKeyRing;

class EmailTemplatesTest {
    private static final Instant PLACED = Instant.parse("2026-12-15T02:16:00Z");
    private static final Instant DUE = PLACED.plusSeconds(3600);
    private static final Instant REPEAT = DUE.plusSeconds(86400 + 240);
    private static final Instant TIME = Instant.parse("2026-12-15T02:12:00Z");
    private static final String ORIGIN = "https://shop.example.invalid";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern PNG = Pattern.compile("src=\"cid:([a-z0-9-]+\\.png)@cane\"");
    private final EmailTemplates emails = new EmailTemplates(ORIGIN);

    @ParameterizedTest
    @CsvSource({
        "order_placed, delivery, cod, unpaid, placed, Số tiền cần trả khi nhận hàng",
        "order_placed, delivery, bank, unpaid, placed, BANK &amp; CO",
        "order_placed, pickup, cod, unpaid, placed, Hẹn gặp bạn!",
        "payment_received, delivery, bank, paid, primary, Đã ghi nhận thanh toán",
        "payment_received, delivery, bank, paid, extra, Khoản này được ghi nhận riêng",
        "payment_received, delivery, bank, unpaid, review, Không phát sinh khoản thu mới",
        "payment_received, delivery, bank, refund_pending, primary, Đã ghi nhận tiền cho đơn đã hủy",
        "shipped, delivery, cod, unpaid, sent, Trả khi nhận hàng",
        "shipped, delivery, bank, paid, sent, Bạn không cần trả thêm",
        "ready_pickup, pickup, cod, unpaid, ready, Trả tiền mặt tại quầy",
        "ready_pickup, pickup, bank, paid, ready, Đã thanh toán",
        "completed, delivery, cod, paid, done, Tiền mặt (COD)",
        "completed, pickup, cod, paid, done, Hẹn gặp lại bạn",
        "completed, delivery, bank, paid, done, Chuyển khoản",
        "completed, delivery, cod, unpaid, done, Nếu bạn đã trả tiền mặt",
        "cancelled, delivery, cod, unpaid, cancel, Bạn không cần thanh toán",
        "cancelled, delivery, bank, refund_pending, cancel, Chờ hoàn tiền",
        "delivery_failed_closed, delivery, cod, unpaid, failed, Bạn không cần thanh toán",
        "delivery_failed_closed, delivery, bank, refund_pending, failed, Chờ hoàn tiền",
        "refunded, delivery, bank, refunded, primary, Khoản thanh toán chính",
        "refunded, delivery, bank, paid, extra, CANE chỉ hoàn khoản bổ sung 35.000đ",
        "link_resent, delivery, cod, unpaid, resend, CANE gửi lại liên kết",
        "link_resent, delivery, cod, unpaid, rotate, Liên kết cũ không còn hiệu lực",
        "link_resent, delivery, cod, unpaid, expired, Liên kết đã hết hạn"
    })
    void rendersCustomerScenario(
            String kind, String fulfillment, String method, String payment, String scenario, String expected) {
        var mail = renderCustomer(kind, fulfillment, method, payment, scenario);
        var html = mail.html();
        assertThat(html)
                .contains(expected, "CANETEST01", "09:12 · 15/12/2026", ORIGIN + "/contact")
                .doesNotContain(
                        "Thu Hà",
                        "0000005982",
                        "Phú Xuân",
                        "HIDDEN",
                        "{{",
                        "../assets",
                        "src=\"http",
                        "undefined",
                        "<script",
                        "href=\"#",
                        "null");
        String[] details = {
            "cid:nuoc-mia.png@cane", "cid:tra-mia.png@cane", "Nước mía &amp; tắc", "Trà mía", "Tổng cộng"
        };
        switch (kind) {
            case "payment_received" -> {
                assertThat(html).doesNotContain(details);
                if (scenario.equals("extra") || scenario.equals("review"))
                    assertThat(html).contains("35.000đ").doesNotContain("95.000đ");
                else assertThat(html).contains("95.000đ");
            }
            case "shipped" -> {
                assertThat(html).doesNotContain(details);
                if (payment.equals("paid")) assertThat(html).doesNotContain("95.000đ", "Trả khi nhận hàng");
                else assertThat(html).contains("95.000đ");
            }
            case "link_resent" -> assertThat(html).doesNotContain(details).doesNotContain("95.000đ");
            default ->
                assertThat(html).contains(details).contains(fulfillment.equals("pickup") ? "65.000đ" : "95.000đ");
        }
        assertThat(mail.subject()).contains("CANETEST01");
        if (kind.equals("order_placed") && method.equals("bank"))
            assertThat(html).contains("000TEST", "kiểm tra thủ công");
        else assertThat(html).doesNotContain("000TEST", "BANK &amp; CO");
        if (scenario.equals("review"))
            assertThat(html).contains("09:02 · 15/12/2026", "35.000đ").doesNotContain("Đã thanh toán");
        if (scenario.equals("expired")) assertThat(html).doesNotContain("/orders/view");
        else assertThat(html).contains(ORIGIN + "/orders/view");
        if (kind.equals("cancelled")) assertThat(html).contains("cid:don-da-huy.png@cane");
        if (kind.equals("ready_pickup")) assertThat(html).contains("Quầy mẫu", "Tầng một", "08:00");
        var images = PNG.matcher(html).results().map(match -> match.group(1)).toList();
        assertThat(images).hasSize(html.split("<img ", -1).length - 1);
        for (String image : images)
            assertThat(getClass().getResource("/mail/images/" + image))
                    .as(image)
                    .isNotNull();
        assertThat(html.getBytes(StandardCharsets.UTF_8).length).isLessThan(100_000);
    }

    @Test
    void expiryAlsoRemovesBothOutlookAndStandardButtonsFromOrdinaryMessages() {
        assertThat(renderCustomer("shipped", "delivery", "cod", "unpaid", "expired")
                        .html())
                .contains("Đang giao hàng", "Liên kết xem đơn đã hết hạn", "95.000đ")
                .doesNotContain("/orders/view", "<v:roundrect", "Tổng cộng");
    }

    private EmailTemplates.Email renderCustomer(
            String kind, String fulfillment, String method, String payment, String scenario) {
        var orderId = UUID.randomUUID();
        boolean bank = method.equals("bank");
        boolean expired = scenario.equals("expired");
        var row = order(orderId, fulfillment, bank, TIME.plusSeconds(expired ? -60 : 86400), null);
        boolean principal = !scenario.equals("extra") && !scenario.equals("review");
        var facts = JSON.createObjectNode()
                .put("paymentStatus", payment)
                .put("amountVnd", principal ? row.total() : 35000)
                .put("method", bank ? "bank" : "cash")
                .put("isPrincipal", principal)
                .put("refundedAt", TIME.toString())
                .put("note", "HIDDEN")
                .put("reference", "HIDDEN");
        if (scenario.equals("review")) facts.put("action", "close_review");
        var lines = List.of(
                new GuestOrderRepository.ItemSnapshot(
                        "cane-juice-cup", new GuestOrderView.Item("Nước mía & tắc", "Ly 500 ml", 2, 15000, 30000)),
                new GuestOrderRepository.ItemSnapshot(
                        "cane-tea", new GuestOrderView.Item("Trà mía", "Túi 100 g", 1, 35000, 35000)));
        var event = new JdbcOutboxQueue.Event(
                orderId, null, scenario.equals("rotate") ? "link_rotated" : kind, null, facts, TIME);
        var source = new NotificationSourceLoader.Source(
                event, new NotificationOrderReader.Data(row, lines), TIME.minusSeconds(600), Map.of(), false);
        var lease =
                new OutboxLease(UUID.randomUUID(), kind, orderId, null, UUID.randomUUID(), "email", "HIDDEN", 1, TIME);
        return emails.render(lease, source, expired ? null : ORIGIN + "/orders/view");
    }

    @ParameterizedTest
    @CsvSource({
        "11-den-han, Kiểm tra chuyển khoản, 10:16 · 15/12/2026",
        "12-nhac-lai, Đơn vẫn chờ chuyển khoản, 10:20 · 16/12/2026"
    })
    void remindersKeepTheSameArtworkAndDistinguishTheFirstNotificationFromTheRepeat(
            String scenario, String heading, String eventAt) {
        var message = renderOwner(scenario, "email");
        assertThat(message.subject()).contains("CANETEST01");
        assertThat(message.html().replace("&nbsp;", " ").replace('\u00a0', ' '))
                .contains(
                        heading,
                        eventAt,
                        "09:16 · 15/12/2026",
                        "Nội dung chuyển khoản",
                        "95.000đ",
                        "CANETEST01",
                        "Thu Hà",
                        "•••• 5982",
                        "Phú Xuân",
                        "cid:cho-chuyen-khoan.png@cane",
                        "href=\"" + ORIGIN + "/admin/orders\"")
                .doesNotContain(
                        "Trà mía",
                        "Giấm mía",
                        "cid:tra-mia.png@cane",
                        "cid:cane-vinegar.png@cane",
                        "cid:nhac.png",
                        "/orders/view",
                        "#t=",
                        "0000005982",
                        "HIDDEN",
                        "<pre ",
                        "{{");
        assertThat(message.text()).doesNotContain("Trà mía", "Giấm mía");
        assertThat(message.expiredOrderId()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"11-den-han, Kiểm tra chuyển khoản", "12-nhac-lai, Nhắc lại chuyển khoản"})
    void telegramRemindersOmitThePersonalDetailsUsedByOwnerEmail(String scenario, String heading) {
        var message = renderOwner(scenario, "telegram");
        assertThat(message.telegramButtonUrl()).isEqualTo(ORIGIN + "/admin/orders");
        assertThat(message.text())
                .contains("CANETEST01", heading, "95.000đ", "Chờ tiền")
                .doesNotContain("Thu Hà", "5982", "Phú Xuân", "cid:", "<html", "HIDDEN", "/orders/view", "#t=");
    }

    private NotificationRenderer.Rendered renderOwner(String scenario, String channel) {
        boolean first = scenario.equals("11-den-han");
        var time = first ? DUE : REPEAT;
        var kind = first ? "owner_payment_due" : "owner_alert";
        var orderId = UUID.randomUUID();
        var facts = JSON.createObjectNode().put("alertType", "payment_due").put("note", "HIDDEN");
        var event = new JdbcOutboxQueue.Event(orderId, null, kind, null, facts, time);
        var order = order(orderId, "delivery", true, PLACED.plusSeconds(86400 * 90), DUE);
        var items = List.of(
                new GuestOrderRepository.ItemSnapshot(
                        "cane-tea", new GuestOrderView.Item("Trà mía", "Túi 100 g", 1, 35000, 35000)),
                new GuestOrderRepository.ItemSnapshot(
                        "cane-vinegar", new GuestOrderView.Item("Giấm mía", "Chai 330 ml", 1, 30000, 30000)));
        var source = new NotificationSourceLoader.Source(
                event, new NotificationOrderReader.Data(order, items), null, Map.of(), false);
        var lease = new OutboxLease(
                UUID.randomUUID(),
                kind,
                orderId,
                null,
                UUID.randomUUID(),
                channel,
                channel.equals("email") ? "owner@example.invalid" : "123456",
                1,
                time);
        var tokens = new HmacOrderLinkTokens(LinkKeyRing.parse(LinkTestKeys.JSON, "fixture"));
        return new NotificationRenderer(tokens, Clock.fixed(time, ZoneOffset.UTC), ORIGIN, "vi").render(lease, source);
    }

    private static GuestOrderRepository.Snapshot order(
            UUID orderId, String fulfillment, boolean bank, Instant expiresAt, Instant dueAt) {
        int shipping = fulfillment.equals("pickup") ? 0 : 30000;
        return new GuestOrderRepository.Snapshot(
                orderId,
                "CANETEST01",
                dueAt == null ? "cancelled" : "awaiting_payment",
                dueAt == null ? "refunded" : "unpaid",
                fulfillment,
                "Thu Hà",
                "0000005982",
                "HIDDEN@example.invalid",
                JSON.createObjectNode().put("wardName", "Phú Xuân").put("line1", "HIDDEN"),
                JSON.createObjectNode()
                        .put("name", "Quầy mẫu")
                        .put("address", "Tầng một")
                        .put("openingHours", "08:00–18:00")
                        .put("pickupGuidance", "Đọc mã đơn tại quầy."),
                65000,
                shipping,
                65000 + shipping,
                bank
                        ? JSON.createObjectNode()
                                .put("bankName", "BANK & CO")
                                .put("accountNo", "000TEST")
                                .put("accountName", "CANE")
                        : null,
                bank ? "manual" : null,
                dueAt,
                false,
                null,
                null,
                1,
                expiresAt,
                dueAt == null ? TIME.minusSeconds(900) : PLACED);
    }
}
