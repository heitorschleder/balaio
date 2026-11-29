package dev.balaio.orders.order;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

    public record Line(UUID productId, UUID sellerId, String sellerName, String sku, String title, long unitPriceMinor,
            int quantity) {}

    private static final String COLUMNS = """
            id, cart_id, status, buyer_name, buyer_email, total_minor, currency, current_attempt_id,
            decline_reason, cancel_reason, expires_at, created_at""";

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Order order, List<Line> lines) {
        jdbc.sql("""
                        INSERT INTO customer_order (id, cart_id, status, buyer_name, buyer_email, total_minor, currency, expires_at)
                        VALUES (:id, :cart, :status, :name, :email, :total, :currency, :expires)
                        """)
                .param("id", order.id()).param("cart", order.cartId()).param("status", order.status().name())
                .param("name", order.buyerName()).param("email", order.buyerEmail())
                .param("total", order.totalMinor()).param("currency", order.currency())
                .param("expires", java.sql.Timestamp.from(order.expiresAt()))
                .update();
        for (Line line : lines) {
            jdbc.sql("""
                            INSERT INTO order_line (order_id, product_id, seller_id, seller_name, sku, title, unit_price_minor, quantity)
                            VALUES (:order, :product, :seller, :sellerName, :sku, :title, :price, :quantity)
                            """)
                    .param("order", order.id()).param("product", line.productId()).param("seller", line.sellerId())
                    .param("sellerName", line.sellerName()).param("sku", line.sku()).param("title", line.title())
                    .param("price", line.unitPriceMinor()).param("quantity", line.quantity())
                    .update();
        }
    }

    public Optional<Order> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM customer_order WHERE id = :id").param("id", id)
                .query(Order.class).optional();
    }

    /** Locks the order row until the transaction ends. Every status change goes through this lock. */
    public Optional<Order> lock(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM customer_order WHERE id = :id FOR UPDATE").param("id", id)
                .query(Order.class).optional();
    }

    public List<Line> lines(UUID orderId) {
        return jdbc.sql("""
                        SELECT product_id, seller_id, seller_name, sku, title, unit_price_minor, quantity
                        FROM order_line WHERE order_id = :id ORDER BY title, product_id
                        """)
                .param("id", orderId).query(Line.class).list();
    }

    public void setStatus(UUID id, OrderStatus status) {
        jdbc.sql("UPDATE customer_order SET status = :status, updated_at = now() WHERE id = :id")
                .param("id", id).param("status", status.name()).update();
    }

    /** A new payment attempt starts: the order waits on it and forgets the last decline. */
    public void startAttempt(UUID id, UUID attemptId) {
        jdbc.sql("""
                        UPDATE customer_order SET status = 'PAYMENT_PENDING', current_attempt_id = :attempt,
                            decline_reason = NULL, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", id).param("attempt", attemptId).update();
    }

    /** The current attempt failed; the buyer can pay again. */
    public void backToAwaitingPayment(UUID id, String declineReason) {
        jdbc.sql("""
                        UPDATE customer_order SET status = 'AWAITING_PAYMENT', decline_reason = :reason, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", id).param("reason", declineReason).update();
    }

    public void cancel(UUID id, String reason) {
        jdbc.sql("""
                        UPDATE customer_order SET status = 'CANCELLED', cancel_reason = :reason, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", id).param("reason", reason).update();
    }

    /** Unpaid orders past their deadline, oldest first. */
    public List<UUID> expired(int limit) {
        return jdbc.sql("""
                        SELECT id FROM customer_order
                        WHERE status IN ('AWAITING_PAYMENT', 'PAYMENT_PENDING') AND expires_at < now()
                        ORDER BY expires_at LIMIT :limit
                        """)
                .param("limit", limit).query(UUID.class).list();
    }
}
