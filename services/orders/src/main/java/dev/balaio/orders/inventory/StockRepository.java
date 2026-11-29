package dev.balaio.orders.inventory;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stock and reservations. {@code stock.available} already excludes reserved units, so a reservation
 * is one conditional decrement and can never oversell, whatever runs in parallel (ADR 0005).
 */
@Repository
public class StockRepository {

    private final JdbcClient jdbc;

    public StockRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int set(UUID productId, int available) {
        return jdbc.sql("""
                        INSERT INTO stock (product_id, available) VALUES (:p, :a)
                        ON CONFLICT (product_id) DO UPDATE SET available = EXCLUDED.available, updated_at = now()
                        RETURNING available
                        """)
                .param("p", productId).param("a", available).query(Integer.class).single();
    }

    public int available(UUID productId) {
        return jdbc.sql("SELECT available FROM stock WHERE product_id = :p").param("p", productId)
                .query(Integer.class).optional().orElse(0);
    }

    /** Takes {@code quantity} units if that many are left. Run inside the checkout transaction. */
    public boolean take(UUID productId, int quantity) {
        return jdbc.sql("""
                        UPDATE stock SET available = available - :q, updated_at = now()
                        WHERE product_id = :p AND available >= :q
                        """)
                .param("p", productId).param("q", quantity).update() == 1;
    }

    public void reserve(UUID orderId, UUID productId, int quantity) {
        jdbc.sql("INSERT INTO reservation (order_id, product_id, quantity, status) VALUES (:o, :p, :q, 'RESERVED')")
                .param("o", orderId).param("p", productId).param("q", quantity).update();
    }

    /** Puts the order's reserved units back on sale. Reservations already released or sold are left alone. */
    public void release(UUID orderId) {
        // Lock the stock rows in product order first, as checkout takes them, so a release and a
        // checkout sharing products cannot deadlock.
        jdbc.sql("""
                        SELECT product_id FROM stock
                        WHERE product_id IN (SELECT product_id FROM reservation WHERE order_id = :o AND status = 'RESERVED')
                        ORDER BY product_id FOR UPDATE
                        """)
                .param("o", orderId).query(UUID.class).list();
        jdbc.sql("""
                        WITH released AS (
                            UPDATE reservation SET status = 'RELEASED'
                            WHERE order_id = :o AND status = 'RESERVED'
                            RETURNING product_id, quantity
                        )
                        UPDATE stock s SET available = s.available + r.quantity, updated_at = now()
                        FROM released r WHERE s.product_id = r.product_id
                        """)
                .param("o", orderId).update();
    }

    /** The order was paid: its reserved units are sold for good. */
    public void commit(UUID orderId) {
        jdbc.sql("UPDATE reservation SET status = 'COMMITTED' WHERE order_id = :o AND status = 'RESERVED'")
                .param("o", orderId).update();
    }
}
