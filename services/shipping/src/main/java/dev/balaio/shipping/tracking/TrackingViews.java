package dev.balaio.shipping.tracking;

import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentItems;
import dev.balaio.shipping.shipment.ShipmentRepository;
import dev.balaio.shipping.shipment.ShipmentStatus;
import org.springframework.stereotype.Component;

/** Builds the public {@link TrackingView} of a shipment. */
@Component
public class TrackingViews {

    private final ShipmentRepository shipments;
    private final PositionRepository positions;
    private final ShipmentItems items;

    public TrackingViews(ShipmentRepository shipments, PositionRepository positions, ShipmentItems items) {
        this.shipments = shipments;
        this.positions = positions;
        this.items = items;
    }

    public TrackingView of(Shipment s) {
        var timeline = shipments.events(s.id()).stream()
                .map(e -> new TrackingView.Event(e.status(), e.note(), e.occurredAt()))
                .toList();
        var lines = items.of(s).stream().map(i -> new TrackingView.Item(i.title(), i.quantity())).toList();
        // Only while on the way: once delivered, the last point would be the buyer's door.
        TrackingView.Position position = s.status() == ShipmentStatus.PICKED_UP ? positions.latest(s.id()).orElse(null) : null;
        return new TrackingView(s.trackingCode(), s.status().name(), s.sellerName(),
                new TrackingView.Destination(s.city(), s.state()), lines, timeline, position,
                s.returnToSeller() ? Boolean.TRUE : null, s.updatedAt());
    }
}
