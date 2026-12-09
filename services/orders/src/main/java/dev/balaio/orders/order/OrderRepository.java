package dev.balaio.orders.order;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

    /** @param categorySlug the product's catalog category at checkout; null for orders placed before M11 */
    public record Line(UUID productId, UUID sellerId, String sellerName, String sku, String title, long unitPriceMinor,
            int quantity, String categorySlug) {}

    private static final String COLUMNS = """
            id, cart_id, status, buyer_name, buyer_email, buyer_tax_id, total_minor, currency, current_attempt_id,
            decline_reason, cancel_reason, expires_at, created_at, refunded_minor""";

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param buyerId the signed-in buyer's account, null for a guest */
    public void insert(Order order, ShippingAddress address, List<Line> lines, UUID buyerId) {
        jdbc.sql("""
                        INSERT INTO customer_order (id, cart_id, status, buyer_name, buyer_email, buyer_tax_id, total_minor, currency, expires_at,
                            ship_recipient, ship_street, ship_number, ship_complement, ship_district, ship_city, ship_state,
                            ship_postal_code, buyer_id)
                        VALUES (:id, :cart, :status, :name, :email, :taxId, :total, :currency, :expires,
                            :recipient, :street, :number, :complement, :district, :city, :state, :postalCode, :buyerId)
                        """)
                .param("recipient", address.recipient()).param("street", address.street())
                .param("number", address.number()).param("complement", address.complement())
                .param("district", address.district()).param("city", address.city())
                .param("state", address.state()).param("postalCode", address.postalCode())
                .param("id", order.id()).param("cart", order.cartId()).param("status", order.status().name())
                .param("name", order.buyerName()).param("email", order.buyerEmail()).param("taxId", order.buyerTaxId())
                .param("total", order.totalMinor()).param("currency", order.currency())
                .param("expires", java.sql.Timestamp.from(order.expiresAt())).param("buyerId", buyerId)
                .update();
        for (Line line : lines) {
            jdbc.sql("""
                            INSERT INTO order_line (order_id, product_id, seller_id, seller_name, sku, title, unit_price_minor, quantity,
                                category_slug)
                            VALUES (:order, :product, :seller, :sellerName, :sku, :title, :price, :quantity, :category)
                            """)
                    .param("order", order.id()).param("product", line.productId()).param("seller", line.sellerId())
                    .param("sellerName", line.sellerName()).param("sku", line.sku()).param("title", line.title())
                    .param("price", line.unitPriceMinor()).param("quantity", line.quantity())
                    .param("category", line.categorySlug())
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

    /** Empty for orders placed before addresses existed (M3). */
    public Optional<ShippingAddress> shippingAddress(UUID orderId) {
        return jdbc.sql("""
                        SELECT ship_recipient AS recipient, ship_street AS street, ship_number AS number,
                            ship_complement AS complement, ship_district AS district, ship_city AS city,
                            ship_state AS state, ship_postal_code AS postal_code
                        FROM customer_order WHERE id = :id AND ship_street IS NOT NULL
                        """)
                .param("id", orderId).query(ShippingAddress.class).optional();
    }

    public List<Line> lines(UUID orderId) {
        return jdbc.sql("""
                        SELECT product_id, seller_id, seller_name, sku, title, unit_price_minor, quantity, category_slug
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

    /**
     * Records what Vintém has refunded so far; a full refund also makes the order REFUNDED. Never lowers the
     * amount, so an older observation arriving late changes nothing. Returns true when the amount grew.
     */
    public boolean recordRefund(UUID id, long refundedMinor, boolean full) {
        return jdbc.sql("""
                        UPDATE customer_order SET refunded_minor = :refunded,
                            status = CASE WHEN :full THEN 'REFUNDED' ELSE status END, updated_at = now()
                        WHERE id = :id AND refunded_minor < :refunded
                        """)
                .param("id", id).param("refunded", refundedMinor).param("full", full).update() == 1;
    }

    /** When the reconciler next reads the order's payment for refunds; null stops watching it. */
    public void scheduleRefundCheck(UUID id, java.time.Duration in) {
        jdbc.sql("""
                        UPDATE customer_order SET refund_check_at = CASE WHEN CAST(:ms AS BIGINT) IS NULL THEN NULL
                            ELSE now() + :ms * interval '1 millisecond' END
                        WHERE id = :id
                        """)
                .param("id", id).param("ms", in == null ? null : in.toMillis(), java.sql.Types.BIGINT).update();
    }

    /**
     * Leases up to {@code limit} confirmed orders whose refund check is due and returns their current attempt
     * ids: the check moves {@code lease} ahead, so another pass or instance leaves them alone meanwhile.
     */
    public List<UUID> claimRefundChecks(int limit, java.time.Duration lease) {
        return jdbc.sql("""
                        UPDATE customer_order SET refund_check_at = now() + :lease * interval '1 second'
                        WHERE id IN (
                            SELECT id FROM customer_order
                            WHERE refund_check_at <= now()
                            ORDER BY refund_check_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING current_attempt_id
                        """)
                .param("lease", lease.toSeconds()).param("limit", limit).query(UUID.class).list();
    }
}
