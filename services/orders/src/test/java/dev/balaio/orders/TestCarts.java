package dev.balaio.orders;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** Shortcuts for building carts and orders through the API. */
public final class TestCarts {

    private TestCarts() {}

    public static UUID newCart(RestClient api) {
        JsonNode cart = api.post().uri("/carts").retrieve().body(JsonNode.class);
        return UUID.fromString(cart.get("id").asText());
    }

    public static void setItem(RestClient api, UUID cartId, UUID productId, int quantity) {
        api.put().uri("/carts/{c}/items/{p}", cartId, productId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("quantity", quantity)).retrieve().toBodilessEntity();
    }

    public static Map<String, Object> buyer() {
        return Map.of("buyer", Map.of("name", "Ana Lima", "email", "ana@example.com"), "shippingAddress", address());
    }

    public static Map<String, Object> address() {
        return Map.of("recipient", "Ana Lima", "street", "Rua das Flores", "number", "120", "district", "Centro",
                "city", "Curitiba", "state", "PR", "postalCode", "80010-000");
    }
}
