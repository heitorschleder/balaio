package dev.balaio.orders.seller;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.OrderStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads the orders holding at least one line of a seller, with only that seller's lines. */
@Component
class SellerOrders {

    static final int MAX_PAGE_SIZE = 100;

    private record OrderRow(UUID id, OrderStatus status, Instant createdAt, String buyerName, String currency,
            String shipCity, String shipState, long refundedMinor) {}

    private record LineRow(UUID orderId, UUID productId, String sku, String title, long unitPriceMinor, int quantity) {}

    private final JdbcClient jdbc;

    SellerOrders(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Newest first. {@code status} null means every status. */
    SellerOrderView.Page list(UUID sellerId, OrderStatus status, int page, int size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw OrdersException.validation("page must be at least 1 and size between 1 and " + MAX_PAGE_SIZE);
        }
        List<OrderRow> orders = jdbc.sql("""
                        SELECT o.id, o.status, o.created_at, o.buyer_name, o.currency, o.ship_city, o.ship_state, o.refunded_minor
                        FROM customer_order o
                        WHERE EXISTS (SELECT 1 FROM order_line l WHERE l.order_id = o.id AND l.seller_id = :seller)
                          AND (CAST(:status AS TEXT) IS NULL OR o.status = :status)
                        ORDER BY o.created_at DESC, o.id DESC
                        LIMIT :limit OFFSET :offset
                        """)
                .param("seller", sellerId).param("status", status == null ? null : status.name())
                .param("limit", size).param("offset", (long) (page - 1) * size)
                .query(OrderRow.class).list();
        if (orders.isEmpty()) {
            return new SellerOrderView.Page(List.of(), page, size);
        }
        Map<UUID, List<LineRow>> lines = jdbc.sql("""
                        SELECT order_id, product_id, sku, title, unit_price_minor, quantity
                        FROM order_line WHERE seller_id = :seller AND order_id IN (:ids)
                        ORDER BY title, product_id
                        """)
                .param("seller", sellerId).param("ids", orders.stream().map(OrderRow::id).toList())
                .query(LineRow.class).list().stream()
                .collect(Collectors.groupingBy(LineRow::orderId));
        var items = orders.stream().map(o -> view(o, lines.getOrDefault(o.id(), List.of()))).toList();
        return new SellerOrderView.Page(items, page, size);
    }

    private static SellerOrderView view(OrderRow order, List<LineRow> rows) {
        var lines = rows.stream()
                .map(l -> new SellerOrderView.Line(l.productId(), l.sku(), l.title(), l.unitPriceMinor(), l.quantity(),
                        l.unitPriceMinor() * l.quantity()))
                .toList();
        long subtotal = lines.stream().mapToLong(SellerOrderView.Line::lineTotalMinor).sum();
        var destination = order.shipCity() == null ? null : new SellerOrderView.Destination(order.shipCity(), order.shipState());
        return new SellerOrderView(order.id(), order.status(), order.createdAt(), order.buyerName(), destination, lines,
                subtotal, order.refundedMinor() > 0 ? order.refundedMinor() : null, order.currency());
    }
}
