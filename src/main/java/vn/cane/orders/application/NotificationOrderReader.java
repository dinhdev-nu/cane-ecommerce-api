package vn.cane.orders.application;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Read contract for dispatch; caller supplies a consistent read snapshot. No order mutation. */
@Component
public final class NotificationOrderReader {
    private final GuestOrderRepository orders;

    public NotificationOrderReader(GuestOrderRepository orders) {
        this.orders = orders;
    }

    public Data read(UUID id, boolean includeItems) {
        var row = orders.find(id).orElseThrow(() -> new IllegalStateException("Notification order missing"));
        return new Data(row, includeItems ? orders.items(id) : List.of());
    }

    public record Data(GuestOrderRepository.Snapshot order, List<GuestOrderRepository.ItemSnapshot> items) {
        public String phoneMasked() {
            return OrderLinkActions.maskPhone(order.phone());
        }

        @Override
        public String toString() {
            return "NotificationOrder[redacted]";
        }
    }
}
