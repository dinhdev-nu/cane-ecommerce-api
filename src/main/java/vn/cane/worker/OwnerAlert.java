package vn.cane.worker;

import static vn.cane.worker.NotificationRenderer.money;
import static vn.cane.worker.NotificationRenderer.timestamp;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Shared alert facts and next steps. Both channels use the same event and amount. */
record OwnerAlert(String symbol, String title, String action, String image, String button) {
    static OwnerAlert populate(Map<String, Object> model, NotificationSourceLoader.Source source) {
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
        return switch (type) {
            case "confirmed" ->
                new OwnerAlert(
                        "📦",
                        "Đơn chờ chuẩn bị",
                        "Kiểm tra đơn đã xác nhận và bắt đầu chuẩn bị nếu chưa xử lý.",
                        "cho-xu-ly",
                        "Mở đơn để chuẩn bị");
            case "preparing" ->
                new OwnerAlert(
                        "📦",
                        "Kiểm tra tiến độ",
                        "Đơn đang ở bước chuẩn bị. Kiểm tra hàng và cập nhật bước tiếp theo.",
                        "cho-xu-ly",
                        "Kiểm tra tiến độ");
            case "ready_for_pickup" ->
                new OwnerAlert(
                        "🛍️",
                        "Chờ khách lấy hàng",
                        "Kiểm tra với nhân viên tại quầy và liên hệ khách để hẹn giờ nhận hàng.",
                        "cho-xu-ly",
                        "Xem đơn tại quầy");
            case "delivery_issue" ->
                new OwnerAlert(
                        "🛵",
                        "Giao hàng gặp sự cố",
                        "Vào mục Lỗi giao để kiểm tra nguyên nhân và hướng xử lý.",
                        "giao-khong-thanh",
                        "Kiểm tra đơn giao");
            case "cancel_requested" ->
                new OwnerAlert(
                        "↩️",
                        "Khách yêu cầu hủy đơn",
                        "Kiểm tra tiến độ đơn và liên hệ khách để xử lý yêu cầu hủy.",
                        "cho-xu-ly",
                        "Xem yêu cầu hủy");
            case "cod_unpaid" -> {
                model.put("amountLabel", "Tiền COD");
                model.put("amount", money(source.order().order().total()));
                yield new OwnerAlert(
                        "💵",
                        "Chưa ghi nhận thu COD",
                        "Đơn đã giao. Đối chiếu với người giao hàng trước khi xác nhận đã thu.",
                        "kiem-tra-thu",
                        "Kiểm tra khoản thu");
            }
            case "refund_pending" -> {
                model.put("amountLabel", "Tổng đơn");
                model.put("amount", money(source.order().order().total()));
                yield new OwnerAlert(
                        "↩️",
                        "Đơn chờ hoàn tiền",
                        "Mở mục Chờ hoàn để đối chiếu khoản chính, gồm cả phí giao đã thu.",
                        "cho-hoan-tien",
                        "Xem đơn chờ hoàn");
            }
            case "link_expired" -> {
                model.put("expiredAt", timestamp(source.order().order().linkExpiresAt()));
                yield new OwnerAlert(
                        "🔗",
                        "Liên kết xem đơn hết hạn",
                        "Xác minh người nhận rồi chọn Đổi link và gửi để cấp liên kết mới.",
                        "lien-ket-het-han",
                        "Kiểm tra liên kết");
            }
            case "notification_exhausted" -> {
                // A failed receipt notification does not establish a verified order link.
                if (event.paymentId() != null) model.remove("number");
                reference(
                        model,
                        "Mã thông báo",
                        UUID.fromString(event.facts().path("failedOutboxId").asString("")));
                if ("email".equals(source.failedChannel())) model.put("channel", "Email");
                if ("telegram".equals(source.failedChannel())) model.put("channel", "Telegram");
                boolean first = event.kind().equals("notification_exhausted");
                yield new OwnerAlert(
                        first ? "⚠️" : "⏳",
                        first ? "Không gửi được thông báo" : "Nhắc lại · Lỗi gửi thông báo",
                        "Mở mục Lỗi gửi để kiểm tra nguyên nhân và liên hệ người nhận nếu cần.",
                        "loi-gui",
                        "Kiểm tra lỗi gửi");
            }
            case "payment_review", "payment_received", "payment_applied", "payment_resolved", "payment_refunded" ->
                payment(model, source);
            default -> throw new IllegalStateException("Unsupported owner alert");
        };
    }

    private static OwnerAlert payment(Map<String, Object> model, NotificationSourceLoader.Source source) {
        var event = source.event();
        reference(model, "Mã khoản thu", event.paymentId());
        var facts = event.facts();
        if (!facts.path("orderLinkVerified").asBoolean(false)) model.remove("number");
        boolean review = event.ownerAlertType().equals("payment_review");
        String label = switch (event.kind()) {
            case "payment_refunded" -> "Đã hoàn";
            case "owner_alert" -> "Khoản thu";
            default -> NotificationRenderer.vietnameseState(facts.path("method").asString(""));
        };
        model.put("amountLabel", label);
        model.put(
                "amount",
                money(
                        review
                                ? source.receiptAmountVnd()
                                : facts.path("amountVnd").asLong()));
        if (source.receiptConfirmedAt() != null && !event.kind().equals("payment_received")) {
            model.put("receiptTime", timestamp(source.receiptConfirmedAt()));
        }
        return switch (event.kind()) {
            case "owner_alert" ->
                receipt(
                        "⏳",
                        "Nhắc lại · Khoản thu cần đối soát",
                        "Vào Đối soát và lọc Cần rà soát để tìm khoản thu này.");
            case "payment_applied" ->
                receipt(
                        "💳",
                        "Đã áp khoản thu vào đơn",
                        "Kiểm tra kết quả trong mục Đối soát. Không ghi nhận thêm lần nữa.");
            case "payment_refunded" ->
                receipt(
                        "↩️",
                        "Đã hoàn khoản thu",
                        "Kiểm tra liên kết với đơn trong mục Đối soát. Không hoàn lại lần nữa.");
            case "payment_resolved" ->
                receipt(
                        "🔎",
                        "Kiểm tra kết quả đối soát",
                        "Khoản thu đã được xử lý. Kiểm tra liên kết với đơn trong mục Đối soát.");
            default ->
                receipt("🔎", "Khoản thu cần đối soát", "Mở mục Đối soát để kiểm tra giao dịch và đơn liên quan.");
        };
    }

    private static OwnerAlert receipt(String symbol, String title, String action) {
        return new OwnerAlert(symbol, title, action, "kiem-tra-thu", "Kiểm tra khoản thu");
    }

    private static void reference(Map<String, Object> model, String label, UUID id) {
        model.put("referenceLabel", label);
        model.put("reference", id.toString().substring(0, 8));
    }
}
