package dev.balaio.shipping.shipment;

/** READY_FOR_PICKUP → ASSIGNED → PICKED_UP → DELIVERED or DELIVERY_FAILED (ADR 0009). */
public enum ShipmentStatus {
    READY_FOR_PICKUP, ASSIGNED, PICKED_UP, DELIVERED, DELIVERY_FAILED;

    public boolean finished() {
        return this == DELIVERED || this == DELIVERY_FAILED;
    }
}
