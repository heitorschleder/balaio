package dev.balaio.shipping.shipment;

import java.time.Instant;
import java.util.UUID;

/** A shipment row. {@code items} is the JSON array of {@link OrderConfirmed.Item}s. */
public record Shipment(
        UUID id,
        String trackingCode,
        UUID orderId,
        UUID sellerId,
        String sellerName,
        String recipient,
        String street,
        String number,
        String complement,
        String district,
        String city,
        String state,
        String postalCode,
        String items,
        ShipmentStatus status,
        UUID courierId,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {}
