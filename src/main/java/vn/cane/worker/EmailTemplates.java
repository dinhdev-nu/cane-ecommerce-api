package vn.cane.worker;

import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.Template;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import vn.cane.admin.application.CheckoutSettings;
import vn.cane.orders.application.GuestOrderRepository;
import vn.cane.orders.application.NotificationOrderReader;

/** The templates receive only display values, never an event, a receipt or a persistence row. */
final class EmailTemplates {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm · dd/MM/uuuu", Locale.ROOT).withZone(VIETNAM);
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

    private Map<String, Object> model(OutboxLease lease, NotificationSourceLoader.Source source) {
        var url = URI.create(origin);
        if (url.getHost() == null
                || url.getRawUserInfo() != null
                || !url.getRawPath().isEmpty()
                || url.getRawQuery() != null
                || url.getRawFragment() != null
                || !("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme())))
            throw new IllegalStateException("Invalid email public origin");
        var model = new HashMap<String, Object>();
        model.put("eventAt", timestamp(source.event().at()));
        if (source.order() == null) throw new IllegalStateException("Missing order for email");
        order(model, lease.kind(), source);
        return model;
    }

    static boolean isOwnerReminder(OutboxLease lease, JdbcOutboxQueue.Event event) {
        return lease.kind().equals("owner_payment_due")
                || (lease.kind().equals("owner_alert")
                        && event.kind().equals("owner_alert")
                        && "payment_due".equals(event.facts().path("alertType").asString("")));
    }

    NotificationRenderer.Rendered owner(OutboxLease lease, NotificationSourceLoader.Source source) {
        var model = model(lease, source);
        var data = source.order();
        var row = data.order();
        model.put("owner", true);
        model.put("buttonUrl", origin + "/admin/orders");
        model.put("recipient", row.name());
        model.put("maskedPhone", data.phoneMasked());
        boolean pickup = row.fulfillment().equals("pickup");
        String area = pickup ? value(row.store(), "name") : value(row.address(), "wardName");
        if (!area.isBlank()) model.put("area", (pickup ? "Nhận tại " : "Khu vực giao · ") + area);
        boolean first = lease.kind().equals("owner_payment_due");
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
        String title = first ? "Kiểm tra chuyển khoản " + model.get("total") : "Đơn vẫn chờ xác nhận chuyển khoản";
        String subject = title + " · " + row.number();
        model.put("subject", subject);
        return new NotificationRenderer.Rendered(subject, ownerText.execute(model), template.execute(model), null, 0);
    }

    Email render(OutboxLease lease, NotificationSourceLoader.Source source, String viewUrl) {
        var model = model(lease, source);
        model.put("owner", false);
        model.put("origin", origin);
        model.put("buttonUrl", viewUrl == null ? "" : viewUrl);
        model.put("buttonLabel", "Xem đơn hàng");
        model.put("year", source.event().at().atZone(VIETNAM).getYear());
        support(model, source);
        String title = CustomerEmail.populate(model, lease.kind(), source, viewUrl == null);
        String subject = title + " · " + source.order().order().number();
        model.put("subject", subject);
        return new Email(subject, template.execute(model));
    }

    private static void order(Map<String, Object> model, String kind, NotificationSourceLoader.Source source) {
        var data = source.order();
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
                    case "order_placed", "completed", "cancelled", "delivery_failed_closed" -> true;
                    default -> false;
                });
        orderDetails(model, data);
    }

    private static void orderDetails(Map<String, Object> model, NotificationOrderReader.Data data) {
        var row = data.order();
        model.put("placedAt", timestamp(row.createdAt()));
        model.put("subtotal", money(row.subtotal()));
        model.put("shipping", money(row.shippingFee()));
        model.put("items", data.items().stream().map(EmailTemplates::line).toList());
        String summary = data.items().stream()
                .limit(2)
                .map(it -> it.item().quantity() + " × " + it.item().name())
                .collect(Collectors.joining(", "));
        if (data.items().size() > 2) summary += " và " + (data.items().size() - 2) + " món khác";
        model.put("preheader", summary + " · " + model.get("fulfillment") + " · " + model.get("total"));
    }

    private static Map<String, Object> line(GuestOrderRepository.ItemSnapshot line) {
        var item = line.item();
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

    static String timestamp(Instant at) {
        return TIME.format(at);
    }

    static String money(long amount) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + "đ";
    }

    record Email(String subject, String html) {
        @Override
        public String toString() {
            return "Email[redacted]";
        }
    }
}
