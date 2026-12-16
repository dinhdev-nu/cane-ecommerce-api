package vn.cane.worker;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import vn.cane.fixture.LinkTestKeys;
import vn.cane.orders.application.*;
import vn.cane.orders.infrastructure.security.*;

class NotificationRendererTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-11-16T00:00:00Z");
    private final OrderLinkTokens tokens = new HmacOrderLinkTokens(LinkKeyRing.parse(LinkTestKeys.JSON, "fixture"));
    private final NotificationRenderer renderer =
            new NotificationRenderer(tokens, Clock.fixed(NOW, ZoneOffset.UTC), "https://cane.example.test", "vi");

    @ParameterizedTest
    @ValueSource(
            strings = {
                "order_placed",
                "payment_received",
                "shipped",
                "ready_pickup",
                "completed",
                "cancelled",
                "delivery_failed_closed",
                "refunded",
                "link_resent",
                "owner_new_order",
                "owner_payment_due",
                "owner_alert"
            })
    void supportsEveryDispatchKindWithoutExposingNotesOrInternalBankEvidence(String kind) {
        var lease = lease(kind);
        var rendered = renderer.render(lease, source(lease, false));
        assertThat(rendered.text()).doesNotContain("SECRET NOTE", "goodsResolved", "bankReceipt");
        assertThat(rendered.html()).doesNotContain("<script>");
        if (kind.startsWith("owner_")) {
            assertThat(rendered.text()).contains("/admin/orders").doesNotContain("#t=");
            assertThat(rendered.html())
                    .contains("href=\"https://cane.example.test/admin/orders\"")
                    .doesNotContain("<pre ", "#t=", "/orders/view", "SECRET NOTE");
            if (kind.equals("owner_payment_due")) {
                assertThat(rendered.text()).contains("Số tiền cần đối chiếu", "10.000đ");
                assertThat(rendered.html()).contains("cid:cho-chuyen-khoan.png@cane");
            }
        } else {
            assertThat(rendered.text()).contains("Cane Shop", "Hỗ trợ bạn: 0338825982");
            assertThat(rendered.html())
                    .contains("cid:cane.png@cane", "CANEABC123")
                    .doesNotContain("<pre ", "../assets/", "guest@example.invalid", "{{", "SECRET NOTE");
            if (Set.of("payment_received", "shipped", "link_resent").contains(kind)) {
                assertThat(rendered.html()).doesNotContain("cid:nuoc-mia.png@cane", "MOCK &lt;script&gt;");
                assertThat(rendered.text()).doesNotContain("MOCK <script>");
            } else assertThat(rendered.html()).contains("cid:nuoc-mia.png@cane", "MOCK &lt;script&gt;", "10.000đ");
            assertThat(rendered.text()).contains("/orders/view#t=");
            assertThat(rendered.html()).contains("<a href=\"https://cane.example.test/orders/view#t=");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"shipped", "ready_pickup"})
    void cashDueAndPickupInstructionsUseTheEventAndOrderSnapshot(String kind) {
        var lease = lease(kind);
        String due = kind.equals("shipped") ? "Trả khi nhận hàng: " : "Trả tiền mặt tại quầy: ";
        var message = renderer.render(lease, source(lease, false));
        var text = message.text();
        assertThat(text).contains(due + "10.000đ", "Nếu đã thanh toán, bạn không cần trả thêm.");
        assertThat(message.html()).contains("Nếu đã thanh toán, bạn không cần trả thêm.");
        if (kind.equals("ready_pickup"))
            assertThat(text).contains("Quầy mẫu", "MOCK shop", "Giờ mở cửa: 08:00–18:00", "Đọc mã đơn tại quầy.");
        else assertThat(text).doesNotContain("MOCK shop");
        assertThat(renderer.render(lease, source(lease, false, "paid")).text()).doesNotContain(due);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancelled", "delivery_failed_closed"})
    void pendingRefundUsesTheReceiptAmountInsteadOfTheOrderTotal(String kind) {
        var lease = lease(kind);
        assertThat(renderer.render(lease, source(lease, false, "refund_pending"))
                        .text())
                .contains("Số tiền chờ hoàn: 12.345đ");
        assertThat(renderer.render(lease, source(lease, false)).text()).doesNotContain("Số tiền chờ hoàn");
    }

    @Test
    void resentLinkIncludesItsExpiryAndFallsBackToContactWhenSupportIsMissing() {
        var lease = lease("link_resent");
        var active = renderer.render(lease, source(lease, false));
        assertThat(active.text()).contains("Có hiệu lực đến 07:00 · 17/11/2026");
        var expired = source(lease, true);
        var noSupport = new NotificationSourceLoader.Source(expired.event(), expired.order(), null, Map.of(), false);
        assertThat(renderer.render(lease, noSupport).text())
                .contains("đã hết hạn", "https://cane.example.test/contact")
                .doesNotContain("#t=", "Có hiệu lực đến");
    }

    @ParameterizedTest
    @ValueSource(strings = {"paid", "refund_pending"})
    void applyingAnExistingTransferKeepsTheOriginalReceiptTimeAndOutcome(String status) {
        var lease = lease("payment_received");
        var original = source(lease, false, status);
        var event = original.event();
        var facts = JSON.createObjectNode()
                .put("paymentStatus", status)
                .put("amountVnd", 10000)
                .put("method", "bank")
                .put("isPrincipal", true);
        if (status.equals("refund_pending")) facts.put("action", "apply_to_order");
        var applied = new JdbcOutboxQueue.Event(
                event.orderId(), event.paymentId(), "payment_applied", null, facts, event.at());
        var message = renderer.render(
                lease,
                new NotificationSourceLoader.Source(
                        applied, original.order(), original.receiptConfirmedAt(), original.settings(), false));
        assertThat(message.html())
                .contains(
                        "Đã đối chiếu chuyển khoản",
                        "Khoản tiền đã nhận lúc 06:58 · 16/11/2026",
                        "06:59 · 16/11/2026",
                        "10.000đ",
                        status.equals("paid") ? "Đã thanh toán" : "Chờ hoàn tiền")
                .doesNotContain("Đã nhận khoản chuyển thêm");
        assertThat(message.text())
                .contains(
                        "Khoản thu gốc được ghi nhận lúc: " + original.receiptConfirmedAt(),
                        "Liên kết được xác minh lúc: " + event.at(),
                        "trước đó",
                        status.equals("paid") ? "Đã thanh toán" : "Chờ hoàn tiền");
    }

    @ParameterizedTest
    @ValueSource(strings = {"vi", "en"})
    void eventTimeAndReceiptAmountsStayHistoricalWhileLinkUsesCurrentVersionAndExpiry(String language) {
        var lease = lease("payment_received");
        var source = source(lease, false);
        var localized = new NotificationRenderer(
                tokens, Clock.fixed(NOW, ZoneOffset.UTC), "https://cane.example.test", language);
        var message = localized.render(lease, source);
        assertThat(message.text()).contains("12345 VND");
        if (language.equals("vi"))
            assertThat(message.text())
                    .contains(
                            "Khoản thu bổ sung",
                            "trước đó",
                            "Chưa thanh toán",
                            "Khoản thu gốc được ghi nhận lúc: " + NOW.minusSeconds(90),
                            "Liên kết được xác minh lúc: " + NOW.minusSeconds(50));
        else
            assertThat(message.text())
                    .contains(
                            "Additional receipt",
                            "not a new payment",
                            "Payment at this event: unpaid",
                            "Original receipt recorded at: " + NOW.minusSeconds(90),
                            "Link verified at: " + NOW.minusSeconds(50));
        assertThat(message.text()).doesNotContain("Đã thanh toán");
        String token = message.text().split("#t=", 2)[1].split("\n", 2)[0];
        assertThat(tokens.verifySignature(token).version()).isEqualTo(7);
    }

    @Test
    void expiredLinkStillSendsInformationAndSupportWithoutRenewalOrLink() {
        var lease = lease("link_resent");
        var message = renderer.render(lease, source(lease, true));
        assertThat(message.text()).doesNotContain("#t=").contains("đã hết hạn", "Hỗ trợ bạn");
        assertThat(message.html()).doesNotContain("#t=", "/orders/view").contains("Liên kết đã hết hạn", "Nhắn Zalo");
        assertThat(message.expiredOrderId()).isEqualTo(lease.orderId());
        assertThat(message.expiredVersion()).isEqualTo(7);
    }

    private OutboxLease lease(String kind) {
        return new OutboxLease(
                UUID.randomUUID(),
                kind,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "email",
                "fixture@example.invalid",
                1,
                NOW);
    }

    private NotificationSourceLoader.Source source(OutboxLease lease, boolean expired) {
        return source(lease, expired, "unpaid");
    }

    private NotificationSourceLoader.Source source(OutboxLease lease, boolean expired, String paymentStatus) {
        var facts = JSON.createObjectNode()
                .put("status", "confirmed")
                .put("paymentStatus", paymentStatus)
                .put("amountVnd", 12345)
                .put("method", "bank")
                .put("isPrincipal", false)
                .put("orderLinkVerified", true)
                .put("action", "close_review")
                .put("cancelKind", "before_handover")
                .put("refundedAt", NOW.toString())
                .put("note", "SECRET NOTE")
                .put("goodsResolved", "SECRET NOTE");
        if (lease.kind().equals("owner_alert")) facts.put("alertType", "confirmed");
        String event = switch (lease.kind()) {
            case "owner_new_order" -> "order_placed";
            case "payment_received" -> "payment_resolved";
            default -> lease.kind();
        };
        var row = new GuestOrderRepository.Snapshot(
                lease.orderId(),
                "CANEABC123",
                "completed",
                "paid",
                lease.kind().equals("shipped") ? "delivery" : "pickup",
                "MOCK",
                "0338825982",
                "guest@example.invalid",
                null,
                JSON.createObjectNode()
                        .put("name", "Quầy mẫu")
                        .put("address", "MOCK shop")
                        .put("openingHours", "08:00–18:00")
                        .put("pickupGuidance", "Đọc mã đơn tại quầy."),
                10000,
                0,
                10000,
                null,
                null,
                null,
                false,
                null,
                null,
                7,
                expired ? NOW.minusSeconds(1) : NOW.plusSeconds(86400),
                NOW.minusSeconds(100));
        return new NotificationSourceLoader.Source(
                new JdbcOutboxQueue.Event(lease.orderId(), lease.paymentId(), event, null, facts, NOW.minusSeconds(50)),
                new NotificationOrderReader.Data(
                        row,
                        List.of(new GuestOrderRepository.ItemSnapshot(
                                "cane-juice-cup", new GuestOrderView.Item("MOCK <script>", "1 box", 1, 10000, 10000)))),
                NOW.minusSeconds(90),
                Map.of(
                        "support",
                        JSON.createObjectNode()
                                .put("phone", "0338825982")
                                .put("zaloUrl", "https://zalo.me/0338825982")),
                false);
    }
}
