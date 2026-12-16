package vn.cane.worker;

import static vn.cane.worker.NotificationRenderer.money;
import static vn.cane.worker.NotificationRenderer.timestamp;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.Template;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;

/** Vietnamese operational messages for the owner. Only the selected display values reach Telegram. */
final class TelegramTemplate {
    private static final int MAX_LINES = 6;
    private static final Template TEMPLATE = load();

    private TelegramTemplate() {}

    private static Template load() {
        try {
            return Mustache.compiler()
                    .emptyStringIsFalse(true)
                    .withEscaper(NotificationRenderer::escape)
                    .compile(new ClassPathResource("telegram/owner.html").getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load Telegram template", e);
        }
    }

    static NotificationRenderer.Rendered render(
            OutboxLease lease, NotificationSourceLoader.Source source, String origin) {
        NotificationRenderer.validateOrigin(origin);
        var model = new HashMap<String, Object>();
        var event = source.event();
        model.put("time", timestamp(event.at()));
        if (source.order() != null) model.put("number", source.order().order().number());
        var notice = switch (lease.kind()) {
            case "owner_new_order" -> newOrder(model, source);
            case "owner_payment_due" -> transfer(model, source, true);
            case "owner_alert" -> alert(model, source);
            default -> throw new IllegalStateException("Unsupported Telegram notification");
        };
        model.put("title", notice.title());
        model.put("action", notice.action());
        String message = TEMPLATE.execute(model).strip().replace("\r\n", "\n").replaceAll("\n{3,}", "\n\n");
        return new NotificationRenderer.Rendered(notice.title(), message, "", null, 0, origin + "/admin/orders");
    }

    private static void fulfillment(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var row = source.order().order();
        boolean pickup = row.fulfillment().equals("pickup");
        model.put("fulfillment", pickup ? "Nhận tại quầy" : "Giao tận nơi");
        var location = pickup ? row.store() : row.address();
        if (location != null) {
            String area = location.path(pickup ? "name" : "wardName").asString("");
            if (!area.isBlank()) model.put("area", shortText(area, 48));
        }
    }

    private static Notice newOrder(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var data = source.order();
        var row = data.order();
        boolean pickup = row.fulfillment().equals("pickup");
        boolean bank = row.bank() != null;
        var event = source.event();
        String status = event.toStatus() == null ? event.facts().path("status").asString("") : event.toStatus();
        model.put("newOrder", true);
        fulfillment(model, source);
        String payment = event.facts().path("paymentStatus").asString("");
        String state = NotificationRenderer.vietnameseState(status);
        model.put("status", bank ? "Chuyển khoản · " + state : state);
        if (!payment.isEmpty() && !("awaiting_payment".equals(status) && "unpaid".equals(payment)))
            model.put("payment", NotificationRenderer.vietnameseState(payment));
        model.put(
                "items",
                data.items().stream()
                        .limit(MAX_LINES)
                        .map(line -> {
                            var item = line.item();
                            return Map.of(
                                    "qty",
                                    item.quantity(),
                                    "name",
                                    shortText(item.name(), 44),
                                    "unit",
                                    shortText(item.unitLabel(), 28),
                                    "lineTotal",
                                    money(item.lineTotalVnd()));
                        })
                        .toList());
        if (data.items().size() > MAX_LINES) model.put("more", data.items().size() - MAX_LINES);
        if (!pickup) {
            model.put("subtotal", money(row.subtotal()));
            model.put("shipping", row.shippingFee() == 0 ? "Miễn phí" : money(row.shippingFee()));
        }
        boolean collect = !bank && "unpaid".equals(payment);
        model.put("amountLabel", !collect ? "Tổng đơn" : pickup ? "Thu tại quầy" : "Thu khi giao (COD)");
        model.put("amount", money(row.total()));
        return new Notice(
                "🧾 Đơn mới", "awaiting_payment".equals(status) ? "Chờ xác nhận thanh toán trước khi chuẩn bị." : "");
    }

    private static Notice transfer(Map<String, Object> model, NotificationSourceLoader.Source source, boolean first) {
        var row = source.order().order();
        model.put("placedAt", timestamp(row.createdAt()));
        if (row.dueAt() != null) model.put("dueAt", timestamp(row.dueAt()));
        model.put("amountLabel", "Cần đối chiếu");
        model.put("amount", money(row.total()));
        return new Notice(
                first ? "🏦 Kiểm tra chuyển khoản" : "⏳ Nhắc lại chuyển khoản",
                first
                        ? "Mở mục Chờ tiền. Đối chiếu mã đơn và số tiền trước khi xác nhận."
                        : "Đơn vẫn ở mục Chờ tiền. Kiểm tra giao dịch hoặc liên hệ khách nếu cần.");
    }

    private static Notice alert(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var event = source.event();
        String type = event.ownerAlertType();
        String sinceLabel = switch (type) {
            case "confirmed" -> "Đã xác nhận lúc";
            case "preparing" -> "Bắt đầu chuẩn bị";
            case "ready_for_pickup" -> "Sẵn sàng từ";
            case "cod_unpaid" -> "Đã giao lúc";
            case "delivery_issue" -> "Báo lỗi lúc";
            case "refund_pending" -> "Chờ hoàn từ";
            case "notification_exhausted" -> "Hết lượt gửi lúc";
            default -> null;
        };
        String since = event.facts().path("alertSince").asString("");
        if (sinceLabel != null && !since.isBlank()) {
            model.put("sinceLabel", sinceLabel);
            model.put("since", timestamp(Instant.parse(since)));
        }
        if ((sinceLabel != null && !type.equals("notification_exhausted")) || type.equals("cancel_requested"))
            fulfillment(model, source);
        return switch (type) {
            case "payment_due" -> transfer(model, source, false);
            case "confirmed" ->
                new Notice("📦 Đơn chờ chuẩn bị", "Kiểm tra đơn đã xác nhận và bắt đầu chuẩn bị nếu chưa xử lý.");
            case "preparing" ->
                new Notice(
                        "📦 Kiểm tra tiến độ", "Đơn đang ở bước chuẩn bị. Kiểm tra hàng và cập nhật bước tiếp theo.");
            case "ready_for_pickup" ->
                new Notice("🛍️ Chờ khách lấy hàng", "Kiểm tra việc nhận hàng tại quầy trước khi hoàn tất đơn.");
            case "delivery_issue" ->
                new Notice("🛵 Giao hàng gặp sự cố", "Vào mục Lỗi giao để kiểm tra nguyên nhân và hướng xử lý.");
            case "cancel_requested" ->
                new Notice("↩️ Khách yêu cầu hủy đơn", "Kiểm tra tiến độ đơn và liên hệ khách để xử lý yêu cầu hủy.");
            case "cod_unpaid" -> {
                model.put("amountLabel", "Tiền COD");
                model.put("amount", money(source.order().order().total()));
                yield new Notice(
                        "💵 Chưa ghi nhận thu COD",
                        "Đơn đã giao. Đối chiếu với người giao hàng trước khi xác nhận đã thu.");
            }
            case "refund_pending" -> {
                model.put("amountLabel", "Tổng đơn");
                model.put("amount", money(source.order().order().total()));
                yield new Notice(
                        "↩️ Đơn chờ hoàn tiền", "Mở mục Chờ hoàn để đối chiếu khoản chính, gồm cả phí giao đã thu.");
            }
            case "link_expired" -> {
                model.put("expiredAt", timestamp(source.order().order().linkExpiresAt()));
                yield new Notice(
                        "🔗 Liên kết xem đơn hết hạn",
                        "Xác minh người nhận rồi chọn Đổi link và gửi để cấp liên kết mới.");
            }
            case "notification_exhausted" -> {
                reference(
                        model,
                        "Mã thông báo",
                        UUID.fromString(event.facts().path("failedOutboxId").asString("")));
                if ("email".equals(source.failedChannel())) model.put("channel", "Email");
                if ("telegram".equals(source.failedChannel())) model.put("channel", "Telegram");
                yield new Notice(
                        event.kind().equals("notification_exhausted")
                                ? "⚠️ Không gửi được thông báo"
                                : "⏳ Nhắc lại · Lỗi gửi thông báo",
                        "Mở mục Lỗi gửi để kiểm tra nguyên nhân và liên hệ người nhận nếu cần.");
            }
            case "payment_review", "payment_received", "payment_applied", "payment_resolved", "payment_refunded" ->
                payment(model, source);
            default -> throw new IllegalStateException("Unsupported Telegram alert");
        };
    }

    private static Notice payment(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var event = source.event();
        reference(model, "Mã khoản thu", event.paymentId());
        boolean refunded = event.kind().equals("payment_refunded");
        var facts = event.facts();
        if (!facts.path("orderLinkVerified").asBoolean(false)) model.remove("number");
        var amount = facts.path("amountVnd");
        boolean review = event.ownerAlertType().equals("payment_review");
        if (review && source.receiptAmountVnd() != null) {
            model.put("amountLabel", "Khoản thu");
            model.put("amount", money(source.receiptAmountVnd()));
        } else if (amount.isIntegralNumber() && amount.asLong() > 0) {
            String method = switch (facts.path("method").asString("")) {
                case "bank" -> "Chuyển khoản";
                case "cash" -> "Tiền mặt";
                default -> "Khoản thu";
            };
            model.put("amountLabel", refunded ? "Đã hoàn" : method);
            model.put("amount", money(amount.asLong()));
        }
        if (source.receiptConfirmedAt() != null && !event.kind().equals("payment_received")) {
            model.put("receiptTime", timestamp(source.receiptConfirmedAt()));
        }
        if (review)
            return new Notice(
                    "⏳ Nhắc lại · Khoản thu cần đối soát", "Vào Đối soát và lọc Cần rà soát để tìm khoản thu này.");
        if (event.kind().equals("payment_applied"))
            return new Notice(
                    "💳 Đã áp khoản thu vào đơn", "Kiểm tra kết quả trong mục Đối soát. Không ghi nhận thêm lần nữa.");
        if (refunded)
            return new Notice(
                    "↩️ Đã hoàn khoản thu", "Kiểm tra liên kết với đơn trong mục Đối soát. Không hoàn lại lần nữa.");
        if (event.kind().equals("payment_resolved"))
            return new Notice(
                    "🔎 Kiểm tra kết quả đối soát",
                    "Khoản thu đã được xử lý. Kiểm tra liên kết với đơn trong mục Đối soát.");
        return new Notice("🔎 Khoản thu cần đối soát", "Mở mục Đối soát để kiểm tra giao dịch và đơn liên quan.");
    }

    private static void reference(Map<String, Object> model, String label, UUID id) {
        model.put("referenceLabel", label);
        model.put("reference", id.toString().substring(0, 8));
    }

    // Cap each field before escaping so a long order cannot split a Telegram HTML entity.
    private static String shortText(String text, int limit) {
        String clean = text.strip().replaceAll("\\s+", " ");
        return clean.codePointCount(0, clean.length()) <= limit
                ? clean
                : clean.substring(0, clean.offsetByCodePoints(0, limit - 1)) + "…";
    }

    private record Notice(String title, String action) {}
}
