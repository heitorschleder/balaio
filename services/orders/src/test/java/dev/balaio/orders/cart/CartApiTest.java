package dev.balaio.orders.cart;

import static dev.balaio.orders.TestCarts.newCart;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class CartApiTest extends IntegrationTestBase {

    private ResponseEntity<JsonNode> put(UUID cart, UUID product, Object quantity) {
        return api().put().uri("/carts/{c}/items/{p}", cart, product).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("quantity", quantity)).retrieve().toEntity(JsonNode.class);
    }

    @Test
    void createsEmptyCart() {
        var response = api().post().uri("/carts").retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation().getPath()).isEqualTo("/carts/" + response.getBody().get("id").asText());
        assertThat(response.getBody().get("status").asText()).isEqualTo("OPEN");
        assertThat(response.getBody().get("items")).isEmpty();
        assertThat(response.getBody().get("subtotalMinor").asLong()).isZero();
        assertThat(response.getBody().get("currency").asText()).isEqualTo("BRL");
    }

    @Test
    void setItemReplacesQuantityAndPricesInCents() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        var mug = CATALOG.add("Caneca", 3500);
        UUID cart = newCart(api());
        put(cart, coffee.id(), 1);
        put(cart, coffee.id(), 3);
        var response = put(cart, mug.id(), 1);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode items = response.getBody().get("items");
        assertThat(items).hasSize(2);
        JsonNode first = items.get(0);
        assertThat(first.get("productId").asText()).isEqualTo(coffee.id().toString());
        assertThat(first.get("quantity").asInt()).isEqualTo(3);
        assertThat(first.get("unitPriceMinor").asLong()).isEqualTo(4590);
        assertThat(first.get("lineTotalMinor").asLong()).isEqualTo(13770);
        assertThat(first.get("title").asText()).isEqualTo("Café 500 g");
        assertThat(first.get("sellerName").asText()).isEqualTo("Casa Aroma (sample)");
        assertThat(first.get("available").asBoolean()).isTrue();
        assertThat(response.getBody().get("subtotalMinor").asLong()).isEqualTo(13770 + 3500);
    }

    @Test
    void removeItem() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        UUID cart = newCart(api());
        put(cart, coffee.id(), 2);
        var response = api().delete().uri("/carts/{c}/items/{p}", cart, coffee.id()).retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("items")).isEmpty();
    }

    @Test
    void unknownProductRejected() {
        var response = put(newCart(api()), UUID.randomUUID(), 1);
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://balaio.dev/problems/unknown-product");
    }

    @Test
    void quantityBounds() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        UUID cart = newCart(api());
        assertThat(put(cart, coffee.id(), 0).getStatusCode().value()).isEqualTo(422);
        assertThat(put(cart, coffee.id(), 11).getStatusCode().value()).isEqualTo(422);
        assertThat(put(cart, coffee.id(), 1.5).getStatusCode().value()).isEqualTo(422);
        assertThat(put(cart, coffee.id(), 10).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void cartHoldsAtMostThirtyProducts() {
        UUID cart = newCart(api());
        for (int i = 0; i < 30; i++) {
            assertThat(put(cart, CATALOG.add("Item " + i, 100).id(), 1).getStatusCode().value()).isEqualTo(200);
        }
        var response = put(cart, CATALOG.add("One too many", 100).id(), 1);
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().get("type").asText()).endsWith("/cart-full");
    }

    @Test
    void viewMarksVanishedProductUnavailable() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        var mug = CATALOG.add("Caneca", 3500);
        UUID cart = newCart(api());
        put(cart, coffee.id(), 1);
        put(cart, mug.id(), 2);
        CATALOG.remove(coffee.id());

        JsonNode body = api().get().uri("/carts/{c}", cart).retrieve().body(JsonNode.class);
        JsonNode gone = body.get("items").get(0);
        assertThat(gone.get("available").asBoolean()).isFalse();
        assertThat(gone.has("unitPriceMinor")).isFalse();
        assertThat(body.get("subtotalMinor").asLong()).isEqualTo(7000);
    }

    @Test
    void catalogDownGives503() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        UUID cart = newCart(api());
        CATALOG.down(true);
        var response = put(cart, coffee.id(), 1);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(response.getBody().get("type").asText()).endsWith("/catalog-unavailable");
    }

    @Test
    void unknownCartGives404() {
        var response = api().get().uri("/carts/{c}", UUID.randomUUID()).retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }
}
