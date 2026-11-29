package dev.balaio.catalog.search;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Owns the products index. Queries and writes go through the alias, so a later mapping change can
 * build {@code products-v2} beside v1 and swap the alias.
 */
@Component
public class SearchIndex {

    public static final String ALIAS = "products";
    public static final String INDEX = "products-v1";

    private static final Logger log = LoggerFactory.getLogger(SearchIndex.class);

    private final OpenSearchClient client;
    private final SearchOutbox outbox;
    private final String definition;

    public SearchIndex(OpenSearchClient client, SearchOutbox outbox) {
        this.client = client;
        this.outbox = outbox;
        try {
            this.definition = new ClassPathResource("opensearch/products-index.json")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("opensearch/products-index.json is missing from the classpath", e);
        }
    }

    /**
     * Makes sure the alias exists. When it has to create the index, every product is queued first
     * (committed on its own) and the index created after, so a crash in between leaves the backfill
     * queued rather than lost. Queued rows that run before the alias exists just fail and retry.
     *
     * @return false when OpenSearch cannot be reached; the caller tries again later
     */
    public boolean ensure() {
        try {
            if (!client.aliasExists(ALIAS)) {
                int queued = outbox.enqueueAll();
                client.createIndex(INDEX, ALIAS, definition);
                log.info("Created search index {} (alias {}); queued {} products for indexing", INDEX, ALIAS, queued);
            }
            return true;
        } catch (SearchUnavailableException e) {
            log.warn("Search index not ready, will retry: {}", e.getMessage());
            return false;
        }
    }
}
