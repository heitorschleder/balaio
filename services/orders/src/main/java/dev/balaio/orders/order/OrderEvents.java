package dev.balaio.orders.order;

import io.github.heitorschleder.reliability.outbox.Outbox;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Domain events about orders, queued in the transactional outbox so they exist exactly when the state
 * change they describe commits. The relay of the vendored starter publishes them to Kafka (ADR 0008).
 */
@Component
public class OrderEvents {

    public static final String TOPIC = "balaio.orders.v1";
    public static final String ORDER_CONFIRMED = "order.confirmed";
    public static final String ORDER_REFUNDED = "order.refunded";

    /** Payload of {@code order.confirmed}: what shipping needs to send the goods, one package per seller. */
    public record OrderConfirmed(UUID orderId, Instant confirmedAt, Buyer buyer, ShippingAddress shippingAddress,
            List<Package> packages) {}

    /** Payload of {@code order.refunded}: the order's payment was refunded in full (ADR 0017). */
    public record OrderRefunded(UUID orderId, Instant refundedAt, long refundedMinor) {}

    public record Buyer(String name, String email) {}

    public record Package(UUID sellerId, String sellerName, List<Item> items) {}

    public record Item(UUID productId, String sku, String title, int quantity) {}

    private final OrderRepository orders;
    private final Outbox outbox;
    private final Clock clock;

    public OrderEvents(OrderRepository orders, Outbox outbox, Clock clock) {
        this.orders = orders;
        this.outbox = outbox;
        this.clock = clock;
    }

    /**
     * Queues {@code order.confirmed}. Must run in the transaction that confirms the order. Orders placed
     * before M3 carry a null address; shipping refuses those as malformed.
     */
    public void confirmed(UUID orderId) {
        Order order = orders.find(orderId).orElseThrow();
        var bySeller = new LinkedHashMap<UUID, Package>();
        for (OrderRepository.Line line : orders.lines(orderId)) {
            bySeller.computeIfAbsent(line.sellerId(), id -> new Package(id, line.sellerName(), new ArrayList<>()))
                    .items().add(new Item(line.productId(), line.sku(), line.title(), line.quantity()));
        }
        List<Package> packages = bySeller.values().stream()
                .sorted(Comparator.comparing(Package::sellerName).thenComparing(Package::sellerId))
                .toList();
        var event = new OrderConfirmed(orderId, clock.instant(), new Buyer(order.buyerName(), order.buyerEmail()),
                orders.shippingAddress(orderId).orElse(null), packages);
        outbox.append(TOPIC, orderId.toString(), ORDER_CONFIRMED, event);
    }

    /** Queues {@code order.refunded}. Must run in the transaction that marks the order REFUNDED. */
    public void refunded(UUID orderId, long refundedMinor) {
        outbox.append(TOPIC, orderId.toString(), ORDER_REFUNDED, new OrderRefunded(orderId, clock.instant(), refundedMinor));
    }
}
