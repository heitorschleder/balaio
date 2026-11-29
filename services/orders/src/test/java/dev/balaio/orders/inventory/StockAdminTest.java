package dev.balaio.orders.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class StockAdminTest extends IntegrationTestBase {

    private ResponseEntity<JsonNode> setStock(UUID product, String token, Object available) {
        var request = api().put().uri("/admin/stock/{p}", product).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("available", available));
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    @Test
    void operatorSetsStock() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        var response = setStock(coffee.id(), ADMIN_TOKEN, 12);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("available").asInt()).isEqualTo(12);
        assertThat(setStock(coffee.id(), ADMIN_TOKEN, 4).getStatusCode().value()).isEqualTo(200);
        assertThat(available(coffee.id())).isEqualTo(4);
    }

    @Test
    void rejectsUnknownProductAndNegativeStock() {
        assertThat(setStock(UUID.randomUUID(), ADMIN_TOKEN, 1).getStatusCode().value()).isEqualTo(422);
        assertThat(setStock(CATALOG.add("Café", 100).id(), ADMIN_TOKEN, -1).getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void needsTheOperatorToken() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        assertThat(setStock(coffee.id(), null, 1).getStatusCode().value()).isEqualTo(401);
        assertThat(setStock(coffee.id(), "wrong", 1).getStatusCode().value()).isEqualTo(401);
    }
}
