package dev.balaio.shipping.tracking;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * A shipment as anyone holding its tracking code sees it. No street, number or recipient: the code is
 * printed on the package. The position is shown only while the package is on its way (ADR 0009).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrackingView(
        String trackingCode,
        String status,
        String sellerName,
        Destination destination,
        List<Item> items,
        List<Event> timeline,
        Position currentPosition,
        /** True when the order was refunded after the package left the seller; absent otherwise (ADR 0017). */
        Boolean returnToSeller,
        Instant updatedAt) {

    public record Destination(String city, String state) {}

    public record Item(String title, int quantity) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Event(String status, String note, Instant at) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Position(double lat, double lng, Double accuracyM, Instant recordedAt) {}
}
