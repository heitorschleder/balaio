package dev.balaio.orders.seller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/** The seller API authenticates the catalog's seller API keys by asking the catalog, with a cache. */
class SellerAuthTest extends IntegrationTestBase {

    private static String newKey() {
        return "bk_test_" + UUID.randomUUID().toString().replace("-", "");
    }

    private ResponseEntity<JsonNode> list(String authorization) {
        var request = api().get().uri("/seller/orders");
        if (authorization != null) {
            request = request.header("Authorization", authorization);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    private static void assertUnauthenticated(ResponseEntity<JsonNode> response) {
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getHeaders().getFirst("WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(response.getBody().get("type").asText()).endsWith("/unauthenticated");
    }

    @Test
    void missingKeyIs401() {
        assertUnauthenticated(list(null));
    }

    @Test
    void malformedKeyIsRejectedWithoutCallingCatalog() {
        int before = CATALOG.sellerLookups();

        assertUnauthenticated(list("Bearer nope"));
        assertUnauthenticated(list("Basic " + newKey()));
        assertUnauthenticated(list("Bearer bk_test_short"));

        assertThat(CATALOG.sellerLookups()).isEqualTo(before);
    }

    @Test
    void keyTheCatalogRejectsIs401() {
        assertUnauthenticated(list("Bearer " + newKey()));
    }

    @Test
    void catalogDownIs503() {
        CATALOG.down(true);

        var response = list("Bearer " + newKey());

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(response.getBody().get("type").asText()).endsWith("/catalog-unavailable");
    }

    @Test
    void catalogErrorIs503() {
        CATALOG.sellerMeFails(500);

        var response = list("Bearer " + newKey());

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody().get("type").asText()).endsWith("/catalog-unavailable");
    }

    @Test
    void lookupIsCached() {
        String key = newKey();
        CATALOG.addSeller(key, "Loja A (sample)");
        int before = CATALOG.sellerLookups();

        assertThat(list("Bearer " + key).getStatusCode().value()).isEqualTo(200);
        assertThat(list("Bearer " + key).getStatusCode().value()).isEqualTo(200);
        assertThat(CATALOG.sellerLookups()).isEqualTo(before + 1);

        CATALOG.down(true);
        assertThat(list("Bearer " + key).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void rejectedKeysAreNotCached() {
        String key = newKey();
        assertUnauthenticated(list("Bearer " + key));

        CATALOG.addSeller(key, "Loja A (sample)");

        assertThat(list("Bearer " + key).getStatusCode().value()).isEqualTo(200);
    }
}
