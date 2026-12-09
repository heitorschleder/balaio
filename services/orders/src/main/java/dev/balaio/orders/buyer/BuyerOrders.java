package dev.balaio.orders.buyer;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.ShippingAddress;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The orders a buyer placed while signed in. */
@Repository
class BuyerOrders {

    /** One row of "My orders". {@code firstItemTitle} is the title of the order's first line by title. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Summary(UUID id, String status, long totalMinor, Long refundedMinor, String currency, Instant createdAt,
            int itemCount, String firstItemTitle) {}

    /** What the checkout form starts from: the CPF and address of the buyer's newest order. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CheckoutDefaults(String taxId, ShippingAddress shippingAddress) {}

    private final JdbcClient jdbc;
    private final OrderRepository orders;

    BuyerOrders(JdbcClient jdbc, OrderRepository orders) {
        this.jdbc = jdbc;
        this.orders = orders;
    }

    List<Summary> list(UUID buyerId, int limit) {
        return jdbc.sql("""
                        SELECT o.id, o.status, o.total_minor, NULLIF(o.refunded_minor, 0) AS refunded_minor, o.currency,
                            o.created_at,
                            (SELECT COALESCE(SUM(l.quantity), 0) FROM order_line l WHERE l.order_id = o.id) AS item_count,
                            (SELECT l.title FROM order_line l WHERE l.order_id = o.id ORDER BY l.title LIMIT 1) AS first_item_title
                        FROM customer_order o
                        WHERE o.buyer_id = :buyer
                        ORDER BY o.created_at DESC, o.id
                        LIMIT :limit
                        """)
                .param("buyer", buyerId).param("limit", limit)
                .query((rs, n) -> new Summary(rs.getObject("id", UUID.class), rs.getString("status"),
                        rs.getLong("total_minor"), (Long) rs.getObject("refunded_minor", Long.class),
                        rs.getString("currency"), rs.getTimestamp("created_at").toInstant(), rs.getInt("item_count"),
                        rs.getString("first_item_title")))
                .list();
    }

    /** Ids of the buyer's newest orders, newest first. */
    List<UUID> newestIds(UUID buyerId, int limit) {
        return jdbc.sql("SELECT id FROM customer_order WHERE buyer_id = :buyer ORDER BY created_at DESC, id LIMIT :limit")
                .param("buyer", buyerId).param("limit", limit).query(UUID.class).list();
    }

    Optional<CheckoutDefaults> checkoutDefaults(UUID buyerId) {
        return newestIds(buyerId, 1).stream().findFirst().map(id -> new CheckoutDefaults(
                jdbc.sql("SELECT buyer_tax_id FROM customer_order WHERE id = :id").param("id", id)
                        .query(String.class).optional().orElse(null),
                orders.shippingAddress(id).orElse(null)));
    }
}
