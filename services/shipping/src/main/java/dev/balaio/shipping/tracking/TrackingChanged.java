package dev.balaio.shipping.tracking;

import java.util.UUID;

/**
 * Published inside the transaction that changed a shipment; live tracking pushes it to subscribers
 * once that transaction commits.
 */
public sealed interface TrackingChanged {

    UUID shipmentId();

    /** The shipment reached a new status. */
    record Status(UUID shipmentId) implements TrackingChanged {}

    /** The courier reported a position newer than any stored before. */
    record Position(UUID shipmentId, TrackingView.Position position) implements TrackingChanged {}
}
