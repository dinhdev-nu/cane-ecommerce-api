package vn.cane.worker;

import static vn.cane.worker.NotificationRenderer.money;
import static vn.cane.worker.NotificationRenderer.timestamp;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.Template;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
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
        String type = source.event().ownerAlertType();
        if (type.equals("payment_due")) return transfer(model, source, false);
        var alert = OwnerAlert.populate(model, source);
        if (!model.containsKey("reference") && !type.equals("link_expired")) fulfillment(model, source);
        return new Notice(alert.symbol() + " " + alert.title(), alert.action());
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
