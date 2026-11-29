package dev.balaio.catalog.search;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Products whose search document is stale (ADR 0003). Writers call {@link #enqueue} in their own
 * transaction; repeated writes to one product coalesce into one row by bumping its generation.
 * The indexer leases rows with {@link #claim} (no lock is held while it talks to OpenSearch) and
 * removes a row only if its generation did not move in the meantime.
 */
@Repository
public class SearchOutbox {

    /** A leased row: the product to re-index and the generation that lease covers. */
    public record Claim(UUID productId, long generation, int attempts) {}

    static final int MAX_BACKOFF_SECONDS = 300;

    private final JdbcClient jdbc;

    public SearchOutbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(UUID productId) {
        jdbc.sql("""
                INSERT INTO search_outbox (product_id) VALUES (:id)
                ON CONFLICT (product_id) DO UPDATE
                   SET generation = search_outbox.generation + 1, attempts = 0, next_attempt_at = now(), last_error = NULL
                """)
                .param("id", productId)
                .update();
    }

    /** Marks every product for re-indexing (used when the index is created from scratch). */
    int enqueueAll() {
        return jdbc.sql("""
                INSERT INTO search_outbox (product_id) SELECT id FROM product
                ON CONFLICT (product_id) DO UPDATE
                   SET generation = search_outbox.generation + 1, attempts = 0, next_attempt_at = now(), last_error = NULL
                """)
                .update();
    }

    public List<Claim> claim(int limit, Duration lease) {
        return jdbc.sql("""
                UPDATE search_outbox SET next_attempt_at = now() + make_interval(secs => :lease)
                 WHERE product_id IN (SELECT product_id FROM search_outbox
                                       WHERE next_attempt_at <= now()
                                       ORDER BY next_attempt_at
                                       LIMIT :limit
                                         FOR UPDATE SKIP LOCKED)
                RETURNING product_id, generation, attempts""")
                .param("lease", lease.toSeconds())
                .param("limit", limit)
                .query((rs, row) -> new Claim(rs.getObject(1, UUID.class), rs.getLong(2), rs.getInt(3)))
                .list();
    }

    public void complete(Claim claim) {
        jdbc.sql("DELETE FROM search_outbox WHERE product_id = :id AND generation = :generation")
                .param("id", claim.productId())
                .param("generation", claim.generation())
                .update();
    }

    /** Backs off 2, 4, 8 … seconds, capped at five minutes. A newer write (new generation) resets it. */
    public void fail(Claim claim, String error) {
        jdbc.sql("""
                UPDATE search_outbox
                   SET attempts = attempts + 1, last_error = :error,
                       next_attempt_at = now() + make_interval(secs => least(power(2, attempts + 1), :max))
                 WHERE product_id = :id AND generation = :generation""")
                .param("error", error)
                .param("max", MAX_BACKOFF_SECONDS)
                .param("id", claim.productId())
                .param("generation", claim.generation())
                .update();
    }
}
