package dev.balaio.catalog.search;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the indexer in the background. Disabled with {@code catalog.search.indexer-enabled=false}. */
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
        if (indexReady) {
            while (indexer.runOnce() == SearchIndexer.BATCH_SIZE) {
                // a full batch means more may be due; keep going until the backlog is drained
            }
        }
    }
}
