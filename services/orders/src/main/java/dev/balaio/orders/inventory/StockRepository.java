package dev.balaio.orders.inventory;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stock, reservations and the stock ledger. {@code stock.available} already excludes reserved units,
 * so a reservation is one conditional decrement and can never oversell, whatever runs in parallel
 * (ADR 0005). Every change writes a {@code stock_movement} in the caller's transaction (ADR 0007).
 */
@Repository
public class StockRepository {

    private static final int MOVEMENTS_SHOWN = 50;
    static final String RETURN_REASON = "refund: package cancelled before pickup";

    private final JdbcClient jdbc;

    public StockRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Sets the sellable units outright (first load or a recount). Run inside a transaction. */
    public int set(UUID productId, int available) {
        int before = jdbc.sql("SELECT available FROM stock WHERE product_id = :p FOR UPDATE").param("p", productId)
                .query(Integer.class).optional().orElse(0);
        int after = jdbc.sql("""
                        INSERT INTO stock (product_id, available) VALUES (:p, :a)
                        ON CONFLICT (product_id) DO UPDATE SET available = EXCLUDED.available, updated_at = now()
                        RETURNING available
                        """)
                .param("p", productId).param("a", available).query(Integer.class).single();
        record(productId, "SET", after - before, after, null, null, StockActor.OPERATOR);
        return after;
    }

    /**
     * Adds {@code delta} units (negative to write units off) and returns the new available count, or
     * empty when fewer than {@code -delta} units are available. Reserved units cannot be written off.
     */
    public OptionalInt adjust(UUID productId, int delta, String reason, StockActor actor) {
        Optional<Integer> after = delta > 0
                ? jdbc.sql("""
                                INSERT INTO stock (product_id, available) VALUES (:p, :d)
                                ON CONFLICT (product_id) DO UPDATE SET available = stock.available + EXCLUDED.available,
                                    updated_at = now()
                                RETURNING available
                                """)
                        .param("p", productId).param("d", delta).query(Integer.class).optional()
                : jdbc.sql("""
                                UPDATE stock SET available = available + :d, updated_at = now()
                                WHERE product_id = :p AND available + :d >= 0
                                RETURNING available
                                """)
                        .param("p", productId).param("d", delta).query(Integer.class).optional();
        after.ifPresent(available -> record(productId, "ADJUSTED", delta, available, null, reason, actor));
        return after.map(OptionalInt::of).orElse(OptionalInt.empty());
    }

    public int available(UUID productId) {
        return jdbc.sql("SELECT available FROM stock WHERE product_id = :p").param("p", productId)
                .query(Integer.class).optional().orElse(0);
    }

    /** Takes {@code quantity} units for an order if that many are left. Run inside the checkout transaction. */
    public boolean take(UUID orderId, UUID productId, int quantity) {
        Optional<Integer> after = jdbc.sql("""
                        UPDATE stock SET available = available - :q, updated_at = now()
                        WHERE product_id = :p AND available >= :q
                        RETURNING available
                        """)
                .param("p", productId).param("q", quantity).query(Integer.class).optional();
        after.ifPresent(available -> record(productId, "RESERVED", -quantity, available, orderId, null, null));
        return after.isPresent();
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
                        ), restocked AS (
                            UPDATE stock s SET available = s.available + r.quantity, updated_at = now()
                            FROM released r WHERE s.product_id = r.product_id
                            RETURNING s.product_id, s.available, r.quantity
                        )
                        INSERT INTO stock_movement (product_id, kind, delta, available_after, order_id)
                        SELECT product_id, 'RELEASED', quantity, available, :o FROM restocked
                        """)
                .param("o", orderId).update();
    }

    /** The order was paid: its reserved units are sold for good. */
    public void commit(UUID orderId) {
        jdbc.sql("""
                        WITH sold AS (
                            UPDATE reservation SET status = 'COMMITTED'
                            WHERE order_id = :o AND status = 'RESERVED'
                            RETURNING product_id
                        )
                        INSERT INTO stock_movement (product_id, kind, delta, available_after, order_id)
                        SELECT s.product_id, 'SOLD', 0, st.available, :o
                        FROM sold s JOIN stock st ON st.product_id = s.product_id
                        """)
                .param("o", orderId).update();
    }

    /** Empty when the product never had stock. */
    public Optional<StockView> view(UUID productId) {
        Optional<Integer> available = jdbc.sql("SELECT available FROM stock WHERE product_id = :p")
                .param("p", productId).query(Integer.class).optional();
        List<StockMovement> movements = jdbc.sql("""
                        SELECT id, kind, delta, available_after, order_id, reason, actor, created_at
                        FROM stock_movement WHERE product_id = :p ORDER BY id DESC LIMIT :limit
                        """)
                .param("p", productId).param("limit", MOVEMENTS_SHOWN).query(StockMovement.class).list();
        if (available.isEmpty() && movements.isEmpty()) {
            return Optional.empty();
        }
        int reserved = sum(productId, "RESERVED");
        int sold = sum(productId, "COMMITTED");
        return Optional.of(new StockView(productId, available.orElse(0), reserved, sold, movements));
    }

    /**
     * Levels of each product in one query. Products that never had stock are absent from the map.
     */
    public Map<UUID, StockLevels> levels(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        record Row(UUID productId, int available, int reserved, int sold) {}
        return jdbc.sql("""
                        SELECT s.product_id, s.available,
                               COALESCE(SUM(r.quantity) FILTER (WHERE r.status = 'RESERVED'), 0) AS reserved,
                               COALESCE(SUM(r.quantity) FILTER (WHERE r.status = 'COMMITTED'), 0) AS sold
                        FROM stock s LEFT JOIN reservation r ON r.product_id = s.product_id
                        WHERE s.product_id IN (:ids)
                        GROUP BY s.product_id, s.available
                        """)
                .param("ids", productIds).query(Row.class).list().stream()
                .collect(Collectors.toMap(Row::productId, r -> new StockLevels(r.available(), r.reserved(), r.sold())));
    }

    private int sum(UUID productId, String status) {
        return jdbc.sql("SELECT COALESCE(SUM(quantity), 0) FROM reservation WHERE product_id = :p AND status = :s")
                .param("p", productId).param("s", status).query(Integer.class).single();
    }

    private void record(UUID productId, String kind, int delta, int availableAfter, UUID orderId, String reason,
            StockActor actor) {
        jdbc.sql("""
                        INSERT INTO stock_movement (product_id, kind, delta, available_after, order_id, reason, actor)
                        VALUES (:p, :kind, :delta, :after, :order, :reason, :actor)
                        """)
                .param("p", productId).param("kind", kind).param("delta", delta).param("after", availableAfter)
                .param("order", orderId).param("reason", reason).param("actor", actor == null ? null : actor.name())
                .update();
    }

    /**
     * A refunded order's package that never left the seller: puts that seller's sold units of the order back on
     * sale, one RETURNED movement per product, and returns how many units came back. Only for a REFUNDED order,
     * and only once: the reservations move from COMMITTED to RELEASED. Run inside a transaction.
     */
    public int returnPackage(UUID orderId, UUID sellerId) {
        Boolean refunded = jdbc.sql("SELECT status = 'REFUNDED' FROM customer_order WHERE id = :o FOR UPDATE")
                .param("o", orderId).query(Boolean.class).optional().orElse(false);
        if (!refunded) {
            return 0;
        }
        String sellersProducts = "SELECT product_id FROM order_line WHERE order_id = :o AND seller_id = :s";
        // Stock rows in product order, as checkout and release take them.
        jdbc.sql("SELECT product_id FROM stock WHERE product_id IN (" + sellersProducts + ") ORDER BY product_id FOR UPDATE")
                .param("o", orderId).param("s", sellerId).query(UUID.class).list();
        return jdbc.sql("""
                        WITH returned AS (
                            UPDATE reservation SET status = 'RELEASED'
                            WHERE order_id = :o AND status = 'COMMITTED' AND product_id IN (%s)
                            RETURNING product_id, quantity
                        ), restocked AS (
                            UPDATE stock s SET available = s.available + r.quantity, updated_at = now()
                            FROM returned r WHERE s.product_id = r.product_id
                            RETURNING s.product_id, s.available, r.quantity
                        ), recorded AS (
                            INSERT INTO stock_movement (product_id, kind, delta, available_after, order_id, reason)
                            SELECT product_id, 'RETURNED', quantity, available, :o, :reason FROM restocked
                            RETURNING delta
                        )
                        SELECT COALESCE(SUM(delta), 0) FROM recorded
                        """.formatted(sellersProducts))
                .param("o", orderId).param("s", sellerId).param("reason", RETURN_REASON).query(Integer.class).single();
    }
}
