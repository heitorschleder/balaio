package dev.balaio.catalog.search;

import static dev.balaio.catalog.TestProducts.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestProducts;
import dev.balaio.catalog.TestSellers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

// Nothing listens on port 1.
@TestPropertySource(properties = "catalog.search.url=http://127.0.0.1:1")
class SearchUnavailableTest extends IntegrationTestBase {

    @Test
    void searchAnswers503AndWritesStillWork() {
        var response = api().get().uri("/search?q=x").retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(response.getBody().get("type").asText()).endsWith("/search-unavailable");

        var seller = TestSellers.create(api());
        assertThat(TestProducts.post(api(), seller, body("OFF-1", "Lanterna recarregável", "esporte", 5990, "ACTIVE"))
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }
}
