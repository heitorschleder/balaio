package dev.balaio.shipping.shipment;

/**
 * READY_FOR_PICKUP → ASSIGNED → PICKED_UP → DELIVERED or DELIVERY_FAILED (ADR 0009). CANCELLED: the order was
 * refunded before a courier picked the package up (ADR 0017).
 */
public enum ShipmentStatus {
    READY_FOR_PICKUP, ASSIGNED, PICKED_UP, DELIVERED, DELIVERY_FAILED, CANCELLED;

    public boolean finished() {
        return this == DELIVERED || this == DELIVERY_FAILED || this == CANCELLED;
    }
}
