package dev.balaio.shipping.shipment;

import dev.balaio.shipping.tracking.TrackingChanged;
import io.github.heitorschleder.reliability.outbox.Outbox;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a full refund of an order does to its packages (ADR 0017). A package no courier has picked up is
 * cancelled, and {@code shipment.cancelled} tells orders to put its units back on sale. A package that has left
 * the seller keeps its status and is flagged to go back to the seller; returning it is out of scope here.
 */
@Component
public class RefundHandler {

    public static final String TOPIC = "balaio.shipments.v1";
    public static final String SHIPMENT_CANCELLED = "shipment.cancelled";
    /** Timeline notes written by a refund. */
    public static final String ORDER_REFUNDED = "ORDER_REFUNDED";
    public static final String RETURN_TO_SELLER = "RETURN_TO_SELLER";

    /** Payload of {@code shipment.cancelled}. */
    public record ShipmentCancelled(UUID shipmentId, UUID orderId, UUID sellerId, Instant cancelledAt) {}

    private static final Logger log = LoggerFactory.getLogger(RefundHandler.class);

    private final ShipmentRepository shipments;
    private final Outbox outbox;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public RefundHandler(ShipmentRepository shipments, Outbox outbox, ApplicationEventPublisher events,
            TransactionTemplate tx, Clock clock) {
        this.shipments = shipments;
        this.outbox = outbox;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * Applies the refund to every package of the order. The rows are locked first, so a courier step racing with
     * it either lands before (a picked-up package is flagged) or waits and then finds the package cancelled.
     * Applying it twice changes nothing. Joins the caller's transaction.
     */
    public void refunded(UUID orderId) {
        tx.executeWithoutResult(status -> {
            for (Shipment shipment : shipments.lockForOrder(orderId)) {
                if (shipments.cancel(shipment.id())) {
                    shipments.addEvent(shipment.id(), ShipmentStatus.CANCELLED, ORDER_REFUNDED);
                    outbox.append(TOPIC, orderId.toString(), SHIPMENT_CANCELLED,
                            new ShipmentCancelled(shipment.id(), orderId, shipment.sellerId(), clock.instant()));
                    events.publishEvent(new TrackingChanged.Status(shipment.id()));
                    log.info("order {} refunded: shipment {} cancelled", orderId, shipment.id());
                } else if (shipments.flagReturn(shipment.id())) {
                    shipments.addEvent(shipment.id(), shipment.status(), RETURN_TO_SELLER);
                    events.publishEvent(new TrackingChanged.Status(shipment.id()));
                    log.info("order {} refunded: shipment {} goes back to the seller", orderId, shipment.id());
                }
            }
        });
    }
}
