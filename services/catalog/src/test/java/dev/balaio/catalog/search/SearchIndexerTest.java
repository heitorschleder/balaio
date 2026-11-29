package dev.balaio.catalog.search;

import static dev.balaio.catalog.TestProducts.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestProducts;
import dev.balaio.catalog.TestSellers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

class SearchIndexerTest extends IntegrationTestBase {

    @Autowired SearchIndex index;
    @Autowired SearchIndexer indexer;
    @Autowired SearchOutbox outbox;
    @Autowired ProductDocuments documents;
    @Autowired ObjectMapper json;

    private final RestClient openSearch = RestClient.builder().baseUrl(openSearchUrl())
            .defaultStatusHandler(status -> true, (request, response) -> {}).build();

    @BeforeEach
    void indexExists() {
        assertThat(index.ensure()).isTrue();
    }

    private void drain(SearchIndexer anIndexer) {
        while (anIndexer.runOnce().claimed() > 0) {
            // keep going until nothing is due
        }
    }

    private JsonNode document(UUID id) {
        return openSearch.get().uri("/products/_doc/{id}", id).retrieve().body(JsonNode.class);
    }

    private boolean outboxHas(UUID id) {
        return jdbc.sql("SELECT count(*) FROM search_outbox WHERE product_id = :id").param("id", id)
                .query(Long.class).single() == 1;
    }

    private UUID activeProduct(TestSellers.Created seller, String sku) {
        UUID id = TestProducts.create(api(), seller, body(sku, "Bule de ágata", "cozinha", 6990, null));
        TestProducts.put(api(), seller, id, "\"1\"", body(sku, "Bule de ágata", "cozinha", 6990, "ACTIVE"));
        return id;
    }

    @Test
    void indexesActiveProduct() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-1");

        drain(indexer);

        assertThat(outboxHas(id)).isFalse();
        JsonNode doc = document(id);
        assertThat(doc.get("_version").asLong()).isEqualTo(2);
        assertThat(doc.at("/_source/status").asText()).isEqualTo("ACTIVE");
        assertThat(doc.at("/_source/sellerSlug").asText()).isEqualTo(seller.slug());
        assertThat(doc.at("/_source/categoryName").asText()).isEqualTo("Cozinha");
        assertThat(doc.at("/_source/priceMinor").asLong()).isEqualTo(6990);
    }

    @Test
    void updateDuringFlightSurvives() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-2");
        List<SearchOutbox.Claim> claims = outbox.claim(10_000, Duration.ofSeconds(30));
        SearchOutbox.Claim mine = claims.stream().filter(c -> c.productId().equals(id)).findFirst().orElseThrow();

        TestProducts.put(api(), seller, id, "\"2\"", body("IDX-2", "Bule de ágata 1 L", "cozinha", 7490, null));
        outbox.complete(mine);

        assertThat(outboxHas(id)).isTrue();
        drain(indexer);
        assertThat(outboxHas(id)).isFalse();
        JsonNode doc = document(id);
        assertThat(doc.get("_version").asLong()).isEqualTo(3);
        assertThat(doc.at("/_source/title").asText()).isEqualTo("Bule de ágata 1 L");
    }

    @Test
    void staleVersionNeverWins() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-3");
        ProductDocument current = documents.load(List.of(id)).getFirst();
        ProductDocument stale = new ProductDocument(current.id(), 1, "Old title", current.description(),
                current.categorySlug(), current.categoryName(), current.sellerId(), current.sellerSlug(),
                current.sellerName(), 1, current.currency(), "DRAFT", current.createdAt());

        OpenSearchClient client = new OpenSearchClient(openSearchUrl(), json);
        assertThat(client.bulkIndex(SearchIndex.ALIAS, List.of(current)).failures()).isEmpty();
        assertThat(client.bulkIndex(SearchIndex.ALIAS, List.of(stale)).failures()).isEmpty();

        JsonNode doc = document(id);
        assertThat(doc.get("_version").asLong()).isEqualTo(2);
        assertThat(doc.at("/_source/title").asText()).isEqualTo("Bule de ágata");
    }

    @Test
    void unreachableOpenSearchKeepsRows() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-4");
        var offline = new SearchIndexer(outbox, documents, new OpenSearchClient("http://127.0.0.1:1", json));

        drain(offline);

        var row = jdbc.sql("SELECT attempts, last_error, next_attempt_at FROM search_outbox WHERE product_id = :id")
                .param("id", id)
                .query((rs, n) -> new Object[] {rs.getInt(1), rs.getString(2), rs.getTimestamp(3).toInstant()})
                .single();
        assertThat(row[0]).isEqualTo(1);
        assertThat((String) row[1]).contains("unavailable");
        assertThat((Instant) row[2]).isAfter(Instant.now());
    }

    @Test
    void ensureBackfills() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-5");
        drain(indexer);
        assertThat(outboxHas(id)).isFalse();

        assertThat(openSearch.delete().uri("/" + SearchIndex.INDEX).retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(index.ensure()).isTrue();

        assertThat(outboxHas(id)).isTrue();
        long missing = jdbc.sql("SELECT count(*) FROM product p WHERE NOT EXISTS (SELECT 1 FROM search_outbox o WHERE o.product_id = p.id)")
                .query(Long.class).single();
        assertThat(missing).isZero();
        drain(indexer);
        assertThat(document(id).at("/_source/status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void backfillIsQueuedEvenIfIndexCreationFails() {
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-6");
        drain(indexer);
        assertThat(outboxHas(id)).isFalse();
        openSearch.delete().uri("/" + SearchIndex.INDEX).retrieve().toBodilessEntity();

        var failingCreate = new OpenSearchClient(openSearchUrl(), json) {
            @Override
            public void createIndex(String name, String alias, String definitionJson) {
                throw new SearchUnavailableException("simulated crash while creating the index", null);
            }
        };
        assertThat(new SearchIndex(failingCreate, outbox).ensure()).isFalse();

        assertThat(outboxHas(id)).as("products are queued before the index exists").isTrue();
    }

    @Test
    void searchWithoutTheIndexAnswers503() {
        openSearch.delete().uri("/" + SearchIndex.INDEX).retrieve().toBodilessEntity();

        var response = api().get().uri("/search?q=bule").retrieve().toEntity(JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().get("type").asText()).endsWith("/search-unavailable");
    }

    @Test
    void jobRecreatesAnIndexDroppedAtRuntime() {
        var job = new SearchIndexerJob(index, indexer);
        job.tick();
        openSearch.delete().uri("/" + SearchIndex.INDEX).retrieve().toBodilessEntity();
        var seller = TestSellers.create(api());
        UUID id = activeProduct(seller, "IDX-7");

        for (int i = 0; i < 3 && outboxHas(id); i++) {
            job.tick();
        }

        assertThat(outboxHas(id)).isFalse();
        assertThat(document(id).at("/_source/status").asText()).isEqualTo("ACTIVE");
    }
}
