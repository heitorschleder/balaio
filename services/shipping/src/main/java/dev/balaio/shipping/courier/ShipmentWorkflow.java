package dev.balaio.shipping.courier;

import dev.balaio.shipping.error.ShippingException;
import dev.balaio.shipping.shipment.FailureReason;
import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentRepository;
import dev.balaio.shipping.shipment.ShipmentStatus;
import dev.balaio.shipping.tracking.TrackingChanged;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The courier's side of a shipment (ADR 0008). Each step is one conditional UPDATE, so two couriers
 * racing for the same shipment cannot both win, and repeating a step already done returns the current
 * state without writing anything. A shipment assigned to someone else is reported as not found.
 */
@Service
public class ShipmentWorkflow {

    private final ShipmentRepository shipments;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    public ShipmentWorkflow(ShipmentRepository shipments, ApplicationEventPublisher events, TransactionTemplate tx) {
        this.shipments = shipments;
        this.events = events;
        this.tx = tx;
    }

    public Shipment claim(UUID id, Courier courier) {
        Shipment shipment = find(id);
        if (shipment.courierId() != null && !shipment.courierId().equals(courier.id())) {
            throw ShippingException.shipmentTaken();
        }
        if (shipment.status() == ShipmentStatus.ASSIGNED && courier.id().equals(shipment.courierId())) {
            return shipment;
        }
        if (move(id, ShipmentStatus.READY_FOR_PICKUP, ShipmentStatus.ASSIGNED, null, courier.id(), null)) {
            return find(id);
        }
        Shipment now = find(id);
        if (now.status() == ShipmentStatus.ASSIGNED && courier.id().equals(now.courierId())) {
            return now;
        }
        if (now.courierId() != null && !now.courierId().equals(courier.id())) {
            throw ShippingException.shipmentTaken();
        }
        throw ShippingException.invalidTransition(now.status().name(), "claimed");
    }

    /** Gives an assigned shipment back to the pool, before pickup. */
    public Shipment release(UUID id, Courier courier) {
        mine(id, courier);
        if (move(id, ShipmentStatus.ASSIGNED, ShipmentStatus.READY_FOR_PICKUP, courier.id(), null, null)) {
            return find(id);
        }
        throw ShippingException.invalidTransition(find(id).status().name(), "released");
    }

    public Shipment pickUp(UUID id, Courier courier) {
        return step(id, courier, ShipmentStatus.ASSIGNED, ShipmentStatus.PICKED_UP, null, "picked up");
    }

    public Shipment deliver(UUID id, Courier courier) {
        return step(id, courier, ShipmentStatus.PICKED_UP, ShipmentStatus.DELIVERED, null, "delivered");
    }

    public Shipment fail(UUID id, Courier courier, FailureReason reason) {
        return step(id, courier, ShipmentStatus.PICKED_UP, ShipmentStatus.DELIVERY_FAILED, reason, "marked as failed");
    }

    /** The shipment if it is assigned to {@code courier}; not found otherwise. */
    public Shipment mine(UUID id, Courier courier) {
        Shipment shipment = find(id);
        if (!courier.id().equals(shipment.courierId())) {
            throw notFound(id);
        }
        return shipment;
    }

    private Shipment step(UUID id, Courier courier, ShipmentStatus from, ShipmentStatus to, FailureReason reason,
            String action) {
        Shipment shipment = mine(id, courier);
        if (shipment.status() == to) {
            return shipment;
        }
        if (move(id, from, to, courier.id(), courier.id(), reason)) {
            return find(id);
        }
        Shipment now = mine(id, courier);
        if (now.status() == to) {
            return now;
        }
        throw ShippingException.invalidTransition(now.status().name(), action);
    }

    private boolean move(UUID id, ShipmentStatus from, ShipmentStatus to, UUID requiredCourier, UUID newCourier,
            FailureReason reason) {
        return Objects.requireNonNull(tx.execute(status -> {
            String note = reason == null ? null : reason.name();
            if (!shipments.transition(id, from, to, requiredCourier, newCourier, note)) {
                return false;
            }
            shipments.addEvent(id, to, note);
            events.publishEvent(new TrackingChanged.Status(id));
            return true;
        }));
    }

    private Shipment find(UUID id) {
        return shipments.find(id).orElseThrow(() -> notFound(id));
    }

    private static ShippingException notFound(UUID id) {
        return ShippingException.notFound("shipment " + id + " does not exist or is not assigned to you");
    }
}
