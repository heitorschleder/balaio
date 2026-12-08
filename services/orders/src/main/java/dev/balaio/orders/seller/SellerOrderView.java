package dev.balaio.orders.seller;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.balaio.orders.order.OrderStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An order as one of its sellers sees it: only that seller's lines and their subtotal, the buyer's
 * name and the destination city. No e-mail and no street: couriers carry the package (ADR 0015).
 *
 * @param destination null for orders placed before addresses existed (M3)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SellerOrderView(
        UUID id,
        OrderStatus status,
        Instant createdAt,
        String buyerName,
        Destination destination,
        List<Line> lines,
        long subtotalMinor,
        /** Refunded of the whole order's payment (Vintém refunds the order, not a seller's part); absent when nothing. */
        Long refundedMinor,
        String currency) {

    public record Destination(String city, String state) {}

    public record Line(UUID productId, String sku, String title, long unitPriceMinor, int quantity, long lineTotalMinor) {}

    public record Page(List<SellerOrderView> items, int page, int size) {}
}
