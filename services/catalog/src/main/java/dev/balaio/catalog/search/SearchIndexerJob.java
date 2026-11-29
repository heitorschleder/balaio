package dev.balaio.catalog.search;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the indexer in the background. Disabled with {@code catalog.search.indexer-enabled=false}.
 * After a failed batch it checks the index again on the next tick, so an index dropped while the
 * service runs is recreated and backfilled.
 */
@Component
@ConditionalOnProperty(name = "catalog.search.indexer-enabled", havingValue = "true", matchIfMissing = true)
class SearchIndexerJob {

    private final SearchIndex index;
    private final SearchIndexer indexer;
    private boolean indexReady;

    SearchIndexerJob(SearchIndex index, SearchIndexer indexer) {
        this.index = index;
        this.indexer = indexer;
    }

    @Scheduled(fixedDelayString = "${catalog.search.indexer-delay:500ms}")
    void tick() {
        if (!indexReady) {
            indexReady = index.ensure();
        }
        while (indexReady) {
            SearchIndexer.Batch batch = indexer.runOnce();
            if (batch.failed()) {
                indexReady = false; // check the index again next tick; failed rows wait for their backoff
                return;
            }
            if (batch.claimed() < SearchIndexer.BATCH_SIZE) {
                return; // backlog drained
            }
        }
    }
}
