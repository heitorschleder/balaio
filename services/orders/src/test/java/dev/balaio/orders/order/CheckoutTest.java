package dev.balaio.orders.order;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class CheckoutTest extends IntegrationTestBase {

    private ResponseEntity<JsonNode> checkout(UUID cart, Object body) {
        return api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().toEntity(JsonNode.class);
    }

    @Test
    void checkoutReservesStockAndSnapshotsPrices() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        var mug = CATALOG.add("Caneca", 3500);
        stock(coffee.id(), 5);
        stock(mug.id(), 1);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 2);
        setItem(api(), cart, mug.id(), 1);

        var response = checkout(cart, buyer());

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode order = response.getBody();
        assertThat(response.getHeaders().getLocation().getPath()).isEqualTo("/orders/" + order.get("id").asText());
        assertThat(order.get("status").asText()).isEqualTo("AWAITING_PAYMENT");
        assertThat(order.get("totalMinor").asLong()).isEqualTo(2 * 4590 + 3500);
        assertThat(order.get("currency").asText()).isEqualTo("BRL");
        assertThat(order.get("buyer").get("email").asText()).isEqualTo("ana@example.com");
        assertThat(order.get("lines")).hasSize(2);
        assertThat(Instant.parse(order.get("expiresAt").asText()))
                .isBetween(Instant.now().plus(Duration.ofMinutes(14)), Instant.now().plus(Duration.ofMinutes(16)));
        assertThat(available(coffee.id())).isEqualTo(3);
        assertThat(available(mug.id())).isZero();

        // The order keeps the price it was sold at, whatever the catalog says later.
        CATALOG.remove(coffee.id());
        JsonNode read = api().get().uri("/orders/{id}", order.get("id").asText()).retrieve().body(JsonNode.class);
        assertThat(read.get("lines").get(0).get("unitPriceMinor").asLong()).isEqualTo(4590);
        assertThat(read.get("lines").get(0).get("title").asText()).isEqualTo("Café 500 g");

        JsonNode cartAfter = api().get().uri("/carts/{c}", cart).retrieve().body(JsonNode.class);
        assertThat(cartAfter.get("status").asText()).isEqualTo("CHECKED_OUT");
        assertThat(cartAfter.get("orderId").asText()).isEqualTo(order.get("id").asText());
    }

    @Test
    void secondCheckoutReturnsSameOrder() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        stock(coffee.id(), 5);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 1);

        var first = checkout(cart, buyer());
        var second = checkout(cart, buyer());

        assertThat(second.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(available(coffee.id())).isEqualTo(4);
        var edit = api().put().uri("/carts/{c}/items/{p}", cart, coffee.id()).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("quantity", 2)).retrieve().toEntity(JsonNode.class);
        assertThat(edit.getStatusCode().value()).isEqualTo(409);
        assertThat(edit.getBody().get("type").asText()).endsWith("/cart-checked-out");
    }

    @Test
    void outOfStockReservesNothing() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        var mug = CATALOG.add("Caneca", 3500);
        stock(coffee.id(), 5);
        stock(mug.id(), 1);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 2);
        setItem(api(), cart, mug.id(), 3);

        var response = checkout(cart, buyer());

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("type").asText()).endsWith("/out-of-stock");
        assertThat(response.getBody().get("detail").asText()).contains("Caneca").contains("1 left");
        assertThat(available(coffee.id())).isEqualTo(5);
        assertThat(available(mug.id())).isEqualTo(1);
        JsonNode cartAfter = api().get().uri("/carts/{c}", cart).retrieve().body(JsonNode.class);
        assertThat(cartAfter.get("status").asText()).isEqualTo("OPEN");
    }

    @Test
    void productWithoutStockRowIsOutOfStock() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 1);
        assertThat(checkout(cart, buyer()).getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void emptyCartRejected() {
        var response = checkout(newCart(api()), buyer());
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().get("type").asText()).endsWith("/cart-empty");
    }

    @Test
    void vanishedProductRejected() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        stock(coffee.id(), 5);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 1);
        CATALOG.remove(coffee.id());

        var response = checkout(cart, buyer());
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("type").asText()).endsWith("/product-unavailable");
        assertThat(response.getBody().get("detail").asText()).contains(coffee.id().toString());
        assertThat(available(coffee.id())).isEqualTo(5);
    }

    @Test
    void buyerIsValidated() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        stock(coffee.id(), 5);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 1);
        var response = checkout(cart, Map.of("buyer", Map.of("name", "", "email", "not-an-email")));
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().get("detail").asText()).contains("buyer.email").contains("buyer.name");
    }

    @Test
    void catalogDownGives503AndReservesNothing() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        stock(coffee.id(), 5);
        UUID cart = newCart(api());
        setItem(api(), cart, coffee.id(), 1);
        CATALOG.down(true);
        assertThat(checkout(cart, buyer()).getStatusCode().value()).isEqualTo(503);
        assertThat(available(coffee.id())).isEqualTo(5);
    }

    @Test
    void unknownOrderGives404() {
        assertThat(api().get().uri("/orders/{id}", UUID.randomUUID()).retrieve().toBodilessEntity()
                .getStatusCode().value()).isEqualTo(404);
    }
}
