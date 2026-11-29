package dev.balaio.catalog.search;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Products whose search document is stale (ADR 0003). Writers call {@link #enqueue} in their own
 * transaction; repeated writes to one product coalesce into one row by bumping its generation.
 */
@Repository
public class SearchOutbox {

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
}
