package vn.cane.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import vn.cane.orders.application.GuestOrderRepository;
import vn.cane.orders.application.GuestOrderView;
import vn.cane.orders.application.NotificationOrderReader;

class OwnerNotificationTest {
    private static final Instant TIME = Instant.parse("2026-12-15T02:12:00Z");
    private static final String ORIGIN = "https://shop.example.invalid";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID PAYMENT = UUID.fromString("64c3b7ea-2030-4c90-b256-7ba2491c099e");

    @ParameterizedTest
    @CsvSource({
        "delivery, false, Giao tận nơi, Thu khi giao (COD), 95.000đ",
        "pickup, false, Nhận tại quầy, Thu tại quầy, 65.000đ",
        "delivery, true, Giao tận nơi, Chuyển khoản, 95.000đ",
        "pickup, true, Nhận tại quầy, Chuyển khoản, 65.000đ"
    })
    void newOrdersUsePlacedFactsAndOnlyPublicItemFields(
            String fulfillment, boolean bank, String label, String method, String amount) {
        var mail = email("order_placed", fulfillment, bank);
        assertThat(mail.html())
                .contains("Phiếu soạn hàng", "cid:nuoc-mia.png@cane", "Nước mía &amp; tắc", amount)
                .doesNotContain("Đã hủy", "Đã hoàn tiền");
        assertThat(mail.text()).contains("2 × Nước mía & tắc", amount, bank ? "Chờ thanh toán" : "Đã xác nhận");
        if (fulfillment.equals("pickup")) assertThat(mail.html()).doesNotContain("Phí giao hàng", "Tiền mặt (COD)");
        var text = render("order_placed", fulfillment, bank, false).text();
        assertThat(text)
                .contains(
                        "Đơn mới",
                        "<code>CANE8K2M4Q</code>",
                        "09:12 · 15/12/2026",
                        label,
                        method,
                        amount,
                        "2 ×",
                        "Nước mía &amp; tắc",
                        "Ly 500 ml  ·  30.000đ",
                        "Túi 100 g  ·  35.000đ",
                        "Trà mía",
                        "Túi 100 g",
                        bank ? "Chờ thanh toán" : "Đã xác nhận")
                .doesNotContain("Đã hủy", "Đã hoàn tiền", "HIDDEN", "cane-tea", "\n\n\n");
        assertThat(text).containsSubsequence(amount, "2 ×", "Nước mía");
        if (fulfillment.equals("pickup"))
            assertThat(text).contains("CANE Hạ Lang").doesNotContain("Phí giao", "Phú Xuân");
        else assertThat(text).contains("Phường Phú Xuân", "Tạm tính  65.000đ", "Phí giao hàng  30.000đ");
        if (!bank) assertThat(text).contains("Chưa thanh toán");
        else assertThat(text).contains("Tổng đơn").doesNotContain("Thu khi giao", "Thu tại quầy");
    }

    @ParameterizedTest
    @CsvSource({
        "owner_payment_due, Kiểm tra chuyển khoản",
        "payment_due, Nhắc lại chuyển khoản",
        "confirmed, Đơn chờ chuẩn bị",
        "preparing, Kiểm tra tiến độ",
        "ready_for_pickup, Chờ khách lấy hàng",
        "cod_unpaid, Chưa ghi nhận thu COD",
        "delivery_issue, Lỗi giao",
        "refund_pending, Chờ hoàn",
        "cancel_requested, Khách yêu cầu hủy đơn",
        "link_expired, Liên kết xem đơn hết hạn",
        "payment_received, Khoản thu cần đối soát",
        "payment_applied, Đối soát",
        "payment_resolved, Kiểm tra kết quả đối soát",
        "payment_refunded, Đã hoàn khoản thu",
        "payment_review, Khoản thu cần đối soát",
        "notification_exhausted, Lỗi gửi",
        "repeat_failure, Lỗi gửi"
    })
    void eachAlertIdentifiesTheNextActionWithoutRawFacts(String type, String expected) {
        String fulfillment = type.equals("ready_for_pickup") ? "pickup" : "delivery";
        var mail = email(type, fulfillment, !type.equals("cod_unpaid"));
        String body = mail.html() + "\n" + mail.text();
        if (type.equals("link_expired")) assertThat(body).contains("Hết hạn lúc", "CANE8K2M4Q", "Đổi link và gửi");
        if (type.equals("confirmed")) assertThat(body).contains("cid:nuoc-mia.png@cane", "Ly 500 ml");
        else if (type.equals("preparing") || type.equals("ready_for_pickup")) {
            assertThat(mail.html()).contains("Nước mía &amp; tắc");
            assertThat(mail.text()).contains("2 × Nước mía & tắc", "Thu Hà").doesNotContain("Thu\n");
            assertThat(body).doesNotContain("cid:nuoc-mia.png@cane", "Ly 500 ml", "15.000đ");
        } else assertThat(body).doesNotContain("Nước mía", "Trà mía", "cid:nuoc-mia.png@cane");
        if (type.startsWith("payment_") && !type.equals("payment_due") && !type.equals("payment_applied"))
            assertThat(body).contains("35.000đ", "64c3b7ea").doesNotContain("CANE8K2M4Q", "•••• 5982", "95.000đ");
        if (type.equals("refund_pending")) assertThat(body).contains("Tổng đơn").doesNotContain("Số tiền chờ hoàn");
        var message = render(type, fulfillment, !type.equals("cod_unpaid"), false);
        assertThat(message.telegramButtonUrl()).isEqualTo(ORIGIN + "/admin/orders");
        assertThat(message.expiredOrderId()).isNull();
        String text = message.text();
        assertThat(text)
                .contains(expected, "09:12 · 15/12/2026")
                .doesNotContain(
                        "HIDDEN",
                        "0000005982",
                        "Nước mía",
                        "Trà mía",
                        "Attention:",
                        "Alert:",
                        "#t=",
                        "owner_",
                        "\n\n\n",
                        "{{");
        if (type.equals("payment_due") || type.equals("owner_payment_due"))
            assertThat(text)
                    .contains("Đặt lúc  07:12", "Mốc kiểm tra  08:12", "95.000đ")
                    .doesNotContain("hết hạn");
        else if (type.equals("cod_unpaid") || type.equals("refund_pending") || type.equals("payment_applied"))
            assertThat(text).contains("95.000đ");
        else assertThat(text).doesNotContain("95.000đ");
        if (type.equals("payment_review"))
            assertThat(text)
                    .contains("08:42", "64c3b7ea", "35.000đ", "Nhắc lại")
                    .doesNotContain("CANE8K2M4Q");
        if (type.equals("payment_applied")) assertThat(text).contains("Đã áp khoản thu", "CANE8K2M4Q");
        if (type.equals("delivery_issue"))
            assertThat(text).contains("Phường Phú Xuân", "Báo lỗi lúc  08:12 · 14/12/2026");
        if (type.equals("refund_pending"))
            assertThat(text).contains("Tổng đơn", "Chờ hoàn từ").doesNotContain("Đã hoàn");
        if (type.equals("link_expired")) assertThat(text).contains("Hết hạn lúc  09:11", "Đổi link và gửi");
        if (type.equals("cancel_requested"))
            assertThat(text).contains("tiến độ đơn").doesNotContain("trước khi bàn giao", "đã hủy");
        if (type.equals("payment_received") || type.equals("payment_refunded") || type.equals("payment_resolved"))
            assertThat(text).contains("35.000đ", "64c3b7ea").doesNotContain("CANE8K2M4Q", PAYMENT.toString());
        if (type.equals("repeat_failure")) {
            assertThat(text)
                    .contains("82bc591d", "Hết lượt gửi lúc", "Telegram")
                    .doesNotContain("CANE8K2M4Q");
            assertThat(body).contains("82bc591d", "Telegram").doesNotContain("CANE8K2M4Q", "Thu Hà");
        }
        if (type.equals("notification_exhausted"))
            assertThat(text).contains("82bc591d", "Email").doesNotContain("Nhắc lại");
    }

    @Test
    void delayedOrderEmailOmitsRedactedRecipientDetails() {
        var mail = email("delayed_order", "delivery", false);
        for (String content : List.of(mail.html(), mail.text()))
            assertThat(content).contains("CANE8K2M4Q", "95.000đ").doesNotContain("null", "••••", "Phú Xuân", "Thu Hà");
    }

    @Test
    void olderRemindersDoNotUseOrderPlacementAsTheStartOfTheWait() {
        var text =
                render("preparing", "pickup", false, false, false, "telegram").text();
        assertThat(text)
                .contains("Kiểm tra tiến độ", "CANE Hạ Lang", "09:12")
                .doesNotContain("Bắt đầu chuẩn bị", "07:12");
    }

    @Test
    void longOrdersKeepWholeEscapedFieldsAndTotals() {
        var text = render("order_placed", "delivery", false, true).text();
        assertThat(text)
                .contains("&lt;b&gt;", "&amp;", "3 mặt hàng khác", "95.000đ")
                .doesNotContain("<b>HIDDEN", "\uFFFD");
        assertThat(text.length()).isLessThan(4000);
    }

    @Test
    void unknownAlertNeverRendersAnInternalLabel() {
        assertThatThrownBy(() -> render("unknown", "delivery", false, false)).isInstanceOf(IllegalStateException.class);
    }

    private static NotificationRenderer.Rendered render(
            String type, String fulfillment, boolean bank, boolean longOrder) {
        return render(type, fulfillment, bank, longOrder, true, "telegram");
    }

    private static NotificationRenderer.Rendered email(String type, String fulfillment, boolean bank) {
        var mail = render(type, fulfillment, bank, false, true, "email");
        assertThat(mail.subject()).isNotBlank();
        for (String content : List.of(mail.html(), mail.text())) {
            assertThat(content)
                    .contains(ORIGIN + "/admin/orders")
                    .doesNotContain(
                            "HIDDEN", "0000005982", "<pre ", "#t=", "/orders/view", "{{", "owner_alert", "Attention:");
        }
        assertThat(mail.html()).contains("cid:cane.png@cane");
        return mail;
    }

    private static NotificationRenderer.Rendered render(
            String type, String fulfillment, boolean bank, boolean longOrder, boolean hasSince, String channel) {
        boolean redacted = type.equals("delayed_order");
        boolean placed = redacted || type.equals("order_placed");
        boolean first = type.equals("owner_payment_due");
        boolean receipt = type.startsWith("payment_") && !type.equals("payment_due");
        boolean applied = type.equals("payment_applied");
        boolean noOrder = receipt && !type.equals("payment_received") && !applied;
        var id = noOrder ? null : UUID.randomUUID();
        var paymentId = receipt || type.equals("repeat_failure") ? PAYMENT : null;
        String kind = placed ? "owner_new_order" : first ? "owner_payment_due" : "owner_alert";
        String eventKind = switch (type) {
            case "delayed_order" -> "order_placed";
            case "order_placed",
                    "owner_payment_due",
                    "cancel_requested",
                    "notification_exhausted",
                    "payment_received",
                    "payment_resolved",
                    "payment_refunded",
                    "payment_applied" -> type;
            default -> "owner_alert";
        };
        var facts = JSON.createObjectNode().put("note", "HIDDEN").put("reference", "HIDDEN");
        if (placed) facts.put("paymentStatus", "unpaid");
        if (eventKind.equals("owner_alert")) {
            facts.put("alertType", type.equals("repeat_failure") ? "notification_exhausted" : type);
            if (hasSince && !type.equals("link_expired"))
                facts.put("alertSince", TIME.minusSeconds(90000).toString());
        }
        if (type.equals("repeat_failure") || type.equals("notification_exhausted"))
            facts.put("failedOutboxId", "82bc591d-0e44-45c6-9705-85babc61a433");
        if (receipt && !type.equals("payment_review"))
            facts.put("amountVnd", applied ? 95000 : 35000)
                    .put("method", "bank")
                    .put("orderLinkVerified", applied);
        String status = placed ? bank ? "awaiting_payment" : "confirmed" : null;
        var event = new JdbcOutboxQueue.Event(id, paymentId, eventKind, status, facts, TIME);
        var lease =
                new OutboxLease(UUID.randomUUID(), kind, id, paymentId, UUID.randomUUID(), channel, "123456", 1, TIME);
        long shipping = fulfillment.equals("pickup") ? 0 : 30000;
        var row = new GuestOrderRepository.Snapshot(
                id,
                "CANE8K2M4Q",
                "cancelled",
                "refunded",
                fulfillment,
                redacted ? null : "Thu\n Hà",
                redacted ? null : "0000005982",
                redacted ? null : "HIDDEN",
                JSON.createObjectNode().put("wardName", "Phường Phú Xuân").put("line1", "HIDDEN"),
                JSON.createObjectNode().put("name", "CANE Hạ Lang").put("address", "HIDDEN"),
                65000,
                shipping,
                65000 + shipping,
                bank ? JSON.createObjectNode().put("accountNo", "HIDDEN") : null,
                bank ? "manual" : null,
                bank ? TIME.minusSeconds(3600) : null,
                false,
                null,
                null,
                1,
                type.equals("link_expired") ? TIME.minusSeconds(60) : TIME.plusSeconds(60),
                placed ? TIME : TIME.minusSeconds(7200));
        var items = List.of(
                new GuestOrderRepository.ItemSnapshot(
                        "cane-juice-cup", new GuestOrderView.Item("Nước mía & tắc", "Ly 500 ml", 2, 15000, 30000)),
                new GuestOrderRepository.ItemSnapshot(
                        "cane-tea", new GuestOrderView.Item("Trà mía", "Túi 100 g", 1, 35000, 35000)));
        if (longOrder)
            items = java.util.Collections.nCopies(
                    9,
                    new GuestOrderRepository.ItemSnapshot(
                            "test",
                            new GuestOrderView.Item("<b>HIDDEN & " + "🌱".repeat(200), "&".repeat(100), 1, 100, 100)));
        var data = noOrder ? null : new NotificationOrderReader.Data(row, items);
        var source = new NotificationSourceLoader.Source(
                event,
                data,
                receipt ? TIME.minusSeconds(1800) : null,
                Map.of(),
                false,
                receipt ? (applied ? 95000L : 35000L) : null,
                type.equals("repeat_failure") ? "telegram" : type.equals("notification_exhausted") ? "email" : null);
        return new NotificationRenderer(null, Clock.systemUTC(), ORIGIN, "vi").render(lease, source);
    }
}
