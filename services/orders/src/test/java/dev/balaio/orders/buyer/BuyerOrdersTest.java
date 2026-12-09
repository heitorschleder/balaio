package dev.balaio.orders.buyer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Orders placed while signed in belong to the buyer: "My orders" and checkout defaults (ADR 0019). */
class BuyerOrdersTest extends IntegrationTestBase {

    private UUID cartWith(String title, int quantity) {
        var product = CATALOG.add(title, 2490);
        stock(product.id(), 10);
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, product.id(), quantity);
        return cart;
    }

    private ResponseEntity<JsonNode> checkout(UUID cart, String token, Map<String, Object> body) {
        var request = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON).body(body);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    private static Map<String, Object> body(String email, String taxId, String street) {
        var address = new HashMap<>(TestCarts.address());
        address.put("street", street);
        var buyer = new HashMap<String, Object>(Map.of("name", "Ana Souza", "email", email));
        if (taxId != null) {
            buyer.put("taxId", taxId);
        }
        return Map.of("buyer", buyer, "shippingAddress", address);
    }

    private JsonNode myOrders(String token, String query) {
        return api().get().uri("/buyers/me/orders" + query).header("Authorization", "Bearer " + token)
                .retrieve().body(JsonNode.class);
    }

    @Test
    void checkoutWithSessionLinksTheOrder() {
        String token = Buyers.newBuyer(api()).get("token").asText();
        var product = CATALOG.add("Café especial", 2490);
        var other = CATALOG.add("Coador de pano", 1500);
        stock(product.id(), 10);
        stock(other.id(), 10);
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, product.id(), 2);
        TestCarts.setItem(api(), cart, other.id(), 1);

        var order = checkout(cart, token, body("ana@example.com", null, "Rua A"));

        assertThat(order.getStatusCode().value()).isEqualTo(201);
        JsonNode list = myOrders(token, "");
        assertThat(list).hasSize(1);
        JsonNode summary = list.get(0);
        assertThat(summary.get("id").asText()).isEqualTo(order.getBody().get("id").asText());
        assertThat(summary.get("status").asText()).isEqualTo("AWAITING_PAYMENT");
        assertThat(summary.get("itemCount").asInt()).isEqualTo(3);
        assertThat(summary.get("totalMinor").asLong()).isEqualTo(2 * 2490 + 1500);
        assertThat(summary.get("currency").asText()).isEqualTo("BRL");
        assertThat(summary.get("firstItemTitle").asText()).isIn("Café especial", "Coador de pano");
        assertThat(summary.get("createdAt").asText()).isNotBlank();
    }

    @Test
    void ordersAreNewestFirst() {
        String token = Buyers.newBuyer(api()).get("token").asText();
        String first = checkout(cartWith("Primeiro", 1), token, body("a@example.com", null, "Rua A")).getBody()
                .get("id").asText();
        String second = checkout(cartWith("Segundo", 1), token, body("a@example.com", null, "Rua B")).getBody()
                .get("id").asText();

        JsonNode list = myOrders(token, "");

        assertThat(list.get(0).get("id").asText()).isEqualTo(second);
        assertThat(list.get(1).get("id").asText()).isEqualTo(first);
        assertThat(myOrders(token, "?limit=1")).hasSize(1);
    }

    @Test
    void checkoutUsesTheAccountEmail() {
        JsonNode buyer = Buyers.newBuyer(api());
        String token = buyer.get("token").asText();

        var order = checkout(cartWith("Café", 1), token, body("other@example.com", null, "Rua A"));

        assertThat(order.getBody().get("buyer").get("email").asText())
                .isEqualTo(buyer.get("buyer").get("email").asText());
    }

    @Test
    void guestCheckoutStillWorks() {
        String token = Buyers.newBuyer(api()).get("token").asText();

        var order = checkout(cartWith("Café", 1), null, body("ana@example.com", null, "Rua A"));

        assertThat(order.getStatusCode().value()).isEqualTo(201);
        assertThat(jdbc.sql("SELECT buyer_id IS NULL FROM customer_order WHERE id = :id")
                .param("id", UUID.fromString(order.getBody().get("id").asText()))
                .query(Boolean.class).single()).isTrue();
        assertThat(myOrders(token, "")).isEmpty();
    }

    @Test
    void forgedTokenIs401AndNoOrder() {
        UUID cart = cartWith("Café", 1);

        var response = checkout(cart, "bs_" + "x".repeat(43), body("ana@example.com", null, "Rua A"));

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(jdbc.sql("SELECT status FROM cart WHERE id = :id").param("id", cart).query(String.class).single())
                .isEqualTo("OPEN");
    }

    @Test
    void signedOutTokenIs401AtCheckout() {
        String token = Buyers.newBuyer(api()).get("token").asText();
        api().delete().uri("/buyers/sessions/current").header("Authorization", "Bearer " + token).retrieve()
                .toBodilessEntity();

        var response = checkout(cartWith("Café", 1), token, body("ana@example.com", null, "Rua A"));

        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void anotherBuyerSeesNoneOfMyOrders() {
        String mine = Buyers.newBuyer(api()).get("token").asText();
        String theirs = Buyers.newBuyer(api()).get("token").asText();
        checkout(cartWith("Café", 1), mine, body("a@example.com", null, "Rua A"));

        assertThat(myOrders(theirs, "")).isEmpty();
    }

    @Test
    void checkoutDefaultsComeFromTheLatestOrder() {
        String token = Buyers.newBuyer(api()).get("token").asText();
        checkout(cartWith("Café", 1), token, body("a@example.com", "529.982.247-25", "Rua Antiga"));
        checkout(cartWith("Chá", 1), token, body("a@example.com", "529.982.247-25", "Rua Nova"));

        JsonNode defaults = Buyers.me(api(), token).getBody().get("checkoutDefaults");

        assertThat(defaults.get("taxId").asText()).isEqualTo("52998224725");
        assertThat(defaults.get("shippingAddress").get("street").asText()).isEqualTo("Rua Nova");
        assertThat(defaults.get("shippingAddress").get("postalCode").asText()).isEqualTo("80010000");
    }

    @Test
    void noOrdersMeansNullDefaults() {
        String token = Buyers.newBuyer(api()).get("token").asText();

        JsonNode me = Buyers.me(api(), token).getBody();

        assertThat(me.get("checkoutDefaults").isNull()).isTrue();
    }

    @Test
    void limitOutOfRangeIsRefused() {
        String token = Buyers.newBuyer(api()).get("token").asText();

        var response = api().get().uri("/buyers/me/orders?limit=51").header("Authorization", "Bearer " + token)
                .retrieve().toEntity(JsonNode.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }
}
