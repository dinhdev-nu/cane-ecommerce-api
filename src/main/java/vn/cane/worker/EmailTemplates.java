package vn.cane.worker;

import static vn.cane.worker.NotificationRenderer.money;
import static vn.cane.worker.NotificationRenderer.timestamp;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.Template;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import vn.cane.admin.application.CheckoutSettings;
import vn.cane.orders.application.GuestOrderRepository;

/** The templates receive only display values, never an event, a receipt or a persistence row. */
final class EmailTemplates {
    private final String origin;
    private final Template template;
    private final Template ownerText;

    EmailTemplates(String origin) {
        this.origin = origin;
        template = Mustache.compiler()
                .emptyStringIsFalse(true)
                .withEscaper(NotificationRenderer::escape)
                .withLoader(name -> new StringReader(resource(name + ".html")))
                .compile(resource("email.html"));
        ownerText =
                Mustache.compiler().escapeHTML(false).emptyStringIsFalse(true).compile(resource("owner.txt"));
    }

    private static String resource(String name) {
        try {
            return new ClassPathResource("mail/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot load email template", failure);
        }
    }

    private Map<String, Object> model(NotificationSourceLoader.Source source) {
        NotificationRenderer.validateOrigin(origin);
        var model = new HashMap<String, Object>();
        model.put("eventAt", timestamp(source.event().at()));
        return model;
    }

    NotificationRenderer.Rendered owner(OutboxLease lease, NotificationSourceLoader.Source source) {
        var model = model(source);
        var data = source.order();
        var event = source.event();
        model.put("owner", true);
        model.put("buttonUrl", origin + "/admin/orders");
        if (data != null) model.put("number", data.order().number());
        boolean placed = lease.kind().equals("owner_new_order");
        boolean first = lease.kind().equals("owner_payment_due");
        boolean transfer = first || event.ownerAlertType().equals("payment_due");
        String title;
        if (placed || transfer) {
            order(model, lease, source);
            title = placed ? newOrder(model, source) : reminder(model, first);
        } else {
            var alert = OwnerAlert.populate(model, source);
            title = alert.title();
            model.put("ownerTitle", title);
            model.put("ownerInstruction", alert.action());
            model.put("image", alert.image());
            model.put("buttonLabel", alert.button());
            if (event.ownerAlertType().equals("ready_for_pickup")
                    && "unpaid".equals(data.order().paymentStatus())) {
                model.put("amountLabel", "Thu tại quầy");
                model.put("amount", money(data.order().total()));
            }
            if (!model.containsKey("reference")) {
                order(model, lease, source);
                model.put(
                        "orderHeading",
                        event.ownerAlertType().equals("confirmed") ? "Phiếu soạn hàng" : "Đơn liên quan");
            }
        }
        if (model.containsKey("orderHeading")
                && data.order().name() != null
                && data.order().phone() != null) {
            var row = data.order();
            model.put("recipient", row.name().replaceAll("(?U)\\s+", " ").strip());
            model.put("maskedPhone", data.phoneMasked());
            boolean pickup = row.fulfillment().equals("pickup");
            String area = pickup ? value(row.store(), "name") : value(row.address(), "wardName");
            if (!area.isBlank()) model.put("area", (pickup ? "Nhận tại " : "Khu vực giao · ") + area);
        }
        String subject = title
                + (model.containsKey("number") ? " · " + model.get("number") : " · " + model.get("reference") + "…");
        model.put("subject", subject);
        model.putIfAbsent("preheader", model.get("ownerInstruction"));
        return new NotificationRenderer.Rendered(
                subject, ownerText.execute(model).strip(), template.execute(model), null, 0);
    }

    private static String newOrder(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var event = source.event();
        String status = event.toStatus() == null ? value(event.facts(), "status") : event.toStatus();
        boolean waiting = "awaiting_payment".equals(status);
        boolean pickup = source.order().order().fulfillment().equals("pickup");
        model.put("newOrder", true);
        model.put("status", NotificationRenderer.vietnameseState(status));
        model.put("orderHeading", "Phiếu soạn hàng");
        model.put("buttonLabel", waiting ? "Kiểm tra chuyển khoản" : "Mở đơn để chuẩn bị");
        model.put(
                "ownerInstruction",
                waiting
                        ? "Đối chiếu mã đơn và số tiền. Chờ xác nhận thanh toán trước khi chuẩn bị."
                        : pickup
                                ? "Báo khách khi đơn sẵn sàng và thu tiền tại quầy khi khách đến nhận."
                                : "Kiểm tra địa chỉ trong trang quản trị trước khi bàn giao. Thu tiền khi giao hàng.");
        return "Đơn mới · " + (waiting ? "Chờ chuyển khoản" : model.get("fulfillment")) + " · " + model.get("total");
    }

    private static String reminder(Map<String, Object> model, boolean first) {
        model.put("transfer", true);
        model.put("image", "cho-chuyen-khoan");
        model.put("amountLabel", "Số tiền cần đối chiếu");
        model.put("amount", model.get("total"));
        model.put("ownerTitle", first ? "Kiểm tra chuyển khoản" : "Đơn vẫn chờ chuyển khoản");
        model.put(
                "ownerSubtitle",
                first
                        ? "Đã đến giờ nhắc. Đơn vẫn chờ xác nhận."
                        : "Đã qua lần nhắc đầu. Kiểm tra lại khoản chuyển của khách.");
        model.put(
                "ownerInstruction",
                "Đơn vẫn được giữ sau giờ nhắc. Nếu chưa thấy tiền vào tài khoản, hãy liên hệ khách để kiểm tra.");
        model.put("orderHeading", "Đơn cần đối chiếu");
        model.put("buttonLabel", "Kiểm tra đơn chờ tiền");
        return first ? "Kiểm tra chuyển khoản " + model.get("total") : "Đơn vẫn chờ xác nhận chuyển khoản";
    }

    Email render(OutboxLease lease, NotificationSourceLoader.Source source, String viewUrl) {
        var model = model(source);
        order(model, lease, source);
        model.put("owner", false);
        model.put("origin", origin);
        model.put("buttonUrl", viewUrl == null ? "" : viewUrl);
        model.put("buttonLabel", "Xem đơn hàng");
        model.put(
                "year", source.event().at().atZone(NotificationRenderer.VIETNAM).getYear());
        support(model, source);
        String title = CustomerEmail.populate(model, lease.kind(), source, viewUrl == null);
        String subject = title + " · " + source.order().order().number();
        model.put("subject", subject);
        return new Email(subject, template.execute(model));
    }

    private static void order(Map<String, Object> model, OutboxLease lease, NotificationSourceLoader.Source source) {
        String kind = lease.kind();
        var data = source.order();
        if (data == null) throw new IllegalStateException("Missing order for email");
        var row = data.order();
        String payment = source.event().facts().path("paymentStatus").asString("");
        model.put("number", row.number());
        model.put("paid", "paid".equals(payment));
        model.put("total", money(row.total()));
        if (NotificationSourceLoader.WITHOUT_ORDER_ITEMS.contains(kind)) return;

        boolean pickup = row.fulfillment().equals("pickup");
        boolean bank = row.bank() != null;
        model.put("bank", bank);
        model.put("pickup", pickup);
        model.put("method", bank ? "Chuyển khoản" : pickup ? "Tiền mặt tại quầy" : "Tiền mặt (COD)");
        model.put("paymentStatus", NotificationRenderer.vietnameseState(payment));
        model.put("fulfillment", pickup ? "Tại cửa hàng" : "Giao tận nơi");
        model.put("orderHeading", "Chi tiết đơn hàng");
        model.put(
                "showPayment",
                switch (kind) {
                    case "order_placed", "owner_new_order", "completed", "cancelled", "delivery_failed_closed" -> true;
                    default -> false;
                });
        model.put("hideShipping", pickup && kind.startsWith("owner_"));
        model.put("placedAt", timestamp(row.createdAt()));
        model.put("subtotal", money(row.subtotal()));
        model.put("shipping", money(row.shippingFee()));
        if (!NotificationSourceLoader.includesOrderItems(lease, source.event())) return;
        boolean compact =
                kind.equals("owner_alert") && !source.event().ownerAlertType().equals("confirmed");
        model.put("compact", compact);
        model.put(
                "items",
                data.items().stream().map(entry -> line(entry, compact)).toList());
        String summary = data.items().stream()
                .limit(2)
                .map(it -> it.item().quantity() + " × " + it.item().name())
                .collect(Collectors.joining(", "));
        if (data.items().size() > 2) summary += " và " + (data.items().size() - 2) + " món khác";
        model.put("preheader", summary + " · " + model.get("fulfillment") + " · " + model.get("total"));
    }

    private static Map<String, Object> line(GuestOrderRepository.ItemSnapshot line, boolean compact) {
        var item = line.item();
        if (compact) return Map.of("name", item.name(), "qty", item.quantity());
        String image = switch (line.sku()) {
            case "cane-juice-cup" -> "nuoc-mia";
            case "cane-tea" -> "tra-mia";
            case "cane-juice-bottle",
                    "cane-candy",
                    "cane-syrup",
                    "cane-molasses",
                    "raw-cane-sugar",
                    "whole-cane-sugar",
                    "cane-vinegar" -> line.sku();
            default -> "";
        };
        return Map.of(
                "image",
                image,
                "name",
                item.name(),
                "unit",
                item.unitLabel(),
                "qty",
                item.quantity(),
                "unitPrice",
                money(item.unitPriceVnd()),
                "lineTotal",
                money(item.lineTotalVnd()));
    }

    private void support(Map<String, Object> model, NotificationSourceLoader.Source source) {
        JsonNode support = source.settings().get("support");
        String phone = value(support, "phone");
        String zalo = value(support, "zaloUrl");
        if (!phone.matches("\\+?[0-9]{9,15}")) phone = "";
        if (!zalo.regionMatches(true, 0, "https://", 0, 8)) zalo = "";
        model.put("phone", phone);
        model.put("zalo", zalo);
        model.put("contactUrl", zalo.isEmpty() ? origin + "/contact" : zalo);
        model.put("contactLabel", zalo.isEmpty() ? "Liên hệ CANE" : "Nhắn CANE qua Zalo");
        var store = source.order().order().store();
        model.put("address", value(store == null ? source.settings().get("store") : store, "address"));
    }

    static String value(JsonNode node, String key) {
        String text = node == null ? null : CheckoutSettings.text(node, key);
        return text == null ? "" : text;
    }

    record Email(String subject, String html) {
        @Override
        public String toString() {
            return "Email[redacted]";
        }
    }
}
