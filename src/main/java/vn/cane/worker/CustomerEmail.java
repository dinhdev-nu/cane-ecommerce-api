package vn.cane.worker;

import static vn.cane.worker.EmailTemplates.value;
import static vn.cane.worker.NotificationRenderer.money;
import static vn.cane.worker.NotificationRenderer.timestamp;

import java.time.Instant;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import vn.cane.orders.application.GuestOrderRepository;

/** Select customer copy from the immutable event, including when later events have overtaken it. */
final class CustomerEmail {
    private CustomerEmail() {}

    static String populate(
            Map<String, Object> model, String kind, NotificationSourceLoader.Source source, boolean expired) {
        var row = source.order().order();
        var event = source.event();
        var facts = event.facts();
        boolean paid = "paid".equals(value(facts, "paymentStatus"));
        return switch (kind) {
            case "order_placed" -> placed(model, row);
            case "payment_received" -> payment(model, source);
            case "shipped" -> {
                model.put("shipped", true);
                model.put("preheader", paid ? "Đã thanh toán" : "COD lúc bàn giao · " + model.get("total"));
                yield "Đơn hàng đang được giao";
            }
            case "ready_pickup" -> {
                model.put("ready", true);
                var store = row.store();
                model.put("storeName", value(store, "name"));
                model.put("storeAddress", value(store, "address"));
                String hours = value(store, "openingHours");
                model.put(
                        "pickupDetails",
                        (hours.isEmpty() ? "" : "Giờ mở cửa " + hours + ". ") + value(store, "pickupGuidance"));
                yield "Đơn đã sẵn sàng để nhận tại cửa hàng";
            }
            case "completed" -> {
                model.put("completed", true);
                model.put("orderHeading", "Đơn đã nhận");
                model.put("buttonLabel", "Xem lại đơn hàng");
                yield paid ? "Cảm ơn bạn đã nhận hàng" : "Đã giao hàng · Cần kiểm tra thanh toán";
            }
            case "cancelled", "delivery_failed_closed" -> {
                boolean failed = kind.equals("delivery_failed_closed");
                boolean pending = "refund_pending".equals(value(facts, "paymentStatus"));
                model.put("closed", true);
                model.put("failedDelivery", failed);
                model.put("pending", pending);
                if (pending) model.put("amount", amount(facts));
                model.put("orderHeading", failed ? "Đơn đã đóng" : "Đơn đã hủy");
                model.put("buttonLabel", "Xem lại đơn hàng");
                yield (failed ? "Giao hàng không thành công" : "Đã hủy đơn") + (pending ? " · Chờ hoàn tiền" : "");
            }
            case "refunded" -> {
                boolean principal = facts.path("isPrincipal").asBoolean();
                model.put("refunded", true);
                model.put("principal", principal);
                model.put("amount", amount(facts));
                model.put("receiptLabel", principal ? "Khoản thanh toán chính" : "Khoản thu bổ sung");
                model.put("receiptMethod", NotificationRenderer.vietnameseState(value(facts, "method")));
                model.put("refundedAt", timestamp(Instant.parse(value(facts, "refundedAt"))));
                model.put("buttonLabel", "Xem lại đơn hàng");
                yield (principal ? "Đã hoàn khoản chính " : "Đã hoàn khoản bổ sung ") + model.get("amount");
            }
            case "link_resent" -> {
                model.put("link", true);
                String expiresAt = timestamp(row.linkExpiresAt());
                model.put("preheader", expired ? "Liên hệ CANE để nhận liên kết mới." : "Có hiệu lực đến " + expiresAt);
                if (expired) yield "Liên kết xem đơn đã hết hạn";
                boolean rotated = "link_rotated".equals(event.kind());
                model.put("buttonLabel", "Mở đơn hàng");
                model.put("linkIcon", rotated ? "lien-ket-moi" : "thu-lien-ket");
                model.put(
                        "linkIntro",
                        rotated
                                ? "Liên kết cũ không còn hiệu lực. Bạn dùng nút bên dưới để xem đơn nhé."
                                : "CANE gửi lại liên kết để bạn xem đơn mà không cần đăng nhập.");
                model.put("expiresAt", expiresAt);
                String title = rotated ? "Liên kết xem đơn mới" : "Liên kết xem đơn";
                model.put("linkTitle", title);
                yield title;
            }
            default -> throw new IllegalStateException("Unsupported customer email");
        };
    }

    private static String placed(Map<String, Object> model, GuestOrderRepository.Snapshot row) {
        model.put("placed", true);
        if (row.bank() == null)
            return row.fulfillment().equals("pickup")
                    ? "CANE đã xác nhận đơn nhận tại cửa hàng"
                    : "CANE đã xác nhận đơn của bạn";
        for (String field : java.util.List.of("bankName", "accountName", "accountNo")) {
            String text = value(row.bank(), field);
            if (text.isBlank()) throw new IllegalStateException("Missing transfer instructions");
            model.put(field, text);
        }
        model.put("manual", "manual".equals(row.bankMode()));
        return "CANE đã nhận đơn · Chờ chuyển khoản";
    }

    private static String payment(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var facts = source.event().facts();
        boolean principal = facts.path("isPrincipal").asBoolean();
        boolean pending = "refund_pending".equals(value(facts, "paymentStatus"));
        model.put("payment", true);
        model.put("amount", amount(facts));
        if ("close_review".equals(value(facts, "action"))) {
            return receipt(
                    model,
                    "Đã xác minh",
                    "xac-minh",
                    (principal ? "Khoản chính" : "Khoản bổ sung") + " đã nhận lúc "
                            + timestamp(source.receiptConfirmedAt()),
                    "Không phát sinh khoản thu mới",
                    "CANE đã đối chiếu khoản chuyển trước đó với đơn này. Đây không phải một lần thanh toán mới.");
        }
        if (source.event().kind().equals("payment_applied")) {
            return receipt(
                    model,
                    "Đã đối chiếu chuyển khoản",
                    pending ? "cho-hoan-tien" : "xac-minh",
                    pending ? "Khoản chính · Chờ hoàn tiền" : "Khoản chính · Đã thanh toán",
                    "Khoản tiền đã nhận lúc " + timestamp(source.receiptConfirmedAt()),
                    pending
                            ? "CANE đã đối chiếu khoản chuyển trước đó với đơn đã hủy. Bạn không cần chuyển thêm. CANE sẽ báo khi hoàn tiền."
                            : "CANE đã đối chiếu khoản chuyển trước đó với đơn này. Bạn không cần thanh toán thêm khi nhận hàng.");
        }
        if (!principal) {
            return receipt(
                    model,
                    "Đã nhận khoản chuyển thêm",
                    "them-tien",
                    "Chuyển khoản bổ sung",
                    "Khoản này được ghi nhận riêng",
                    "Nếu đây là khoản chuyển nhầm, bạn hãy liên hệ CANE kèm mã đơn.");
        }
        if (pending) {
            return receipt(
                    model,
                    "Đã ghi nhận tiền cho đơn đã hủy",
                    "cho-hoan-tien",
                    "Khoản chính · Chờ hoàn tiền",
                    "CANE sẽ báo khi hoàn tiền",
                    "Đơn đã hủy. Khoản chuyển này được ghi nhận để hoàn lại, bạn không cần thanh toán thêm.");
        }
        model.put("normalPayment", true);
        return receipt(
                model,
                "Đã nhận tiền",
                "nhan-tien",
                "Chuyển khoản chính · Đã thanh toán",
                "Đã ghi nhận thanh toán",
                "Bạn không cần thanh toán thêm khi nhận hàng.");
    }

    private static String receipt(
            Map<String, Object> model, String title, String icon, String label, String heading, String detail) {
        model.put("paymentTitle", title);
        model.put("paymentIcon", icon);
        model.put("paymentLabel", label);
        model.put("preheader", label);
        model.put("paymentHeading", heading);
        model.put("paymentDetail", detail);
        return title + " · " + model.get("amount");
    }

    private static String amount(JsonNode facts) {
        var amount = facts.path("amountVnd");
        if (!amount.isIntegralNumber() || amount.asLong() <= 0) throw new IllegalStateException("Missing event amount");
        return money(amount.asLong());
    }
}
