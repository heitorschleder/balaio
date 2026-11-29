package dev.balaio.orders.cart;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/**
 * A cart with current catalog prices. A product no longer for sale stays in the cart with
 * {@code available: false} and no price, so the shopper sees what changed; it does not count in the
 * subtotal, and checkout refuses the cart until it is removed.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CartView(UUID id, String status, UUID orderId, List<Line> items, long subtotalMinor, String currency) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Line(UUID productId, int quantity, boolean available, String title, String sellerName,
            Long unitPriceMinor, Long lineTotalMinor) {}
}
