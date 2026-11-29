package dev.balaio.catalog.search;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Moves due outbox rows into the search index, one bulk request per batch. */
@Component
public class SearchIndexer {

    static final int BATCH_SIZE = 200;
    static final Duration LEASE = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(SearchIndexer.class);

    private final SearchOutbox outbox;
    private final ProductDocuments documents;
    private final OpenSearchClient client;

    public SearchIndexer(SearchOutbox outbox, ProductDocuments documents, OpenSearchClient client) {
        this.outbox = outbox;
        this.documents = documents;
        this.client = client;
    }

    /** What one batch did: how many rows it claimed (0 when nothing was due) and whether any failed. */
    public record Batch(int claimed, boolean failed) {}

    /** Indexes one batch. */
    public Batch runOnce() {
        List<SearchOutbox.Claim> claims = outbox.claim(BATCH_SIZE, LEASE);
        if (claims.isEmpty()) {
            return new Batch(0, false);
        }
        Map<UUID, ProductDocument> docs = documents.load(claims.stream().map(SearchOutbox.Claim::productId).toList())
                .stream().collect(Collectors.toMap(ProductDocument::id, Function.identity()));
        Map<UUID, String> failures;
        try {
            failures = client.bulkIndex(SearchIndex.ALIAS, List.copyOf(docs.values())).failures();
        } catch (SearchUnavailableException e) {
            log.warn("Indexing {} products failed, will retry: {}", claims.size(), e.getMessage());
            claims.forEach(claim -> outbox.fail(claim, e.getMessage()));
            return new Batch(claims.size(), true);
        }
        for (SearchOutbox.Claim claim : claims) {
            String failure = failures.get(claim.productId());
            if (failure == null) {
                outbox.complete(claim);
            } else {
                log.warn("Indexing product {} failed, will retry: {}", claim.productId(), failure);
                outbox.fail(claim, failure);
            }
        }
        return new Batch(claims.size(), !failures.isEmpty());
    }
}
