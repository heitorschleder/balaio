package dev.balaio.shipping.tracking;

import dev.balaio.shipping.error.ShippingException;
import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentRepository;
import dev.balaio.shipping.shipment.TrackingCodes;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Public tracking: a tracking code, or the order id the buyer already holds, is the capability. */
@RestController
class TrackingController {

    /** {@code returnToSeller}: the order was refunded after the package left the seller (ADR 0017). */
    record OrderShipment(String trackingCode, UUID sellerId, String sellerName, String status, boolean returnToSeller) {}

    private final ShipmentRepository shipments;
    private final TrackingViews views;

    TrackingController(ShipmentRepository shipments, TrackingViews views) {
        this.shipments = shipments;
        this.views = views;
    }

    @GetMapping("/tracking/{code}")
    TrackingView track(@PathVariable String code) {
        return views.of(find(code).orElseThrow(() -> ShippingException.notFound("no shipment has tracking code " + code)));
    }

    /** Empty while the order's confirmation is still on its way to shipping. */
    @GetMapping("/orders/{orderId}/shipments")
    List<OrderShipment> forOrder(@PathVariable UUID orderId) {
        return shipments.forOrder(orderId).stream()
                .map(s -> new OrderShipment(s.trackingCode(), s.sellerId(), s.sellerName(), s.status().name(),
                        s.returnToSeller()))
                .toList();
    }

    Optional<Shipment> find(String code) {
        return TrackingCodes.looksValid(code) ? shipments.findByCode(code) : Optional.empty();
    }
}
