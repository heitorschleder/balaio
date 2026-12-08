package dev.balaio.orders.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import dev.balaio.orders.payment.Reconciler;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class StockLedgerTest extends IntegrationTestBase {

    @Autowired
    Reconciler reconciler;

    private void setStock(UUID product, int available) {
        var response = api().put().uri("/admin/stock/{p}", product).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + ADMIN_TOKEN).body(Map.of("available", available))
                .retrieve().toBodilessEntity();
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    private JsonNode view(UUID product) {
        return api().get().uri("/admin/stock/{p}", product).header("Authorization", "Bearer " + ADMIN_TOKEN)
                .retrieve().body(JsonNode.class);
    }

    private ResponseEntity<JsonNode> adjust(UUID product, String key, Object body) {
        var request = api().post().uri("/admin/stock/{p}/adjustments", product).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + ADMIN_TOKEN).body(body);
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    private UUID checkout(UUID product, int quantity) {
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, product, quantity);
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(TestCarts.buyer()).retrieve().body(JsonNode.class);
        return UUID.fromString(order.get("id").asText());
    }

    private static String movement(JsonNode m) {
        return m.get("kind").asText() + " " + m.get("delta").asInt() + " " + m.get("availableAfter").asInt();
    }

    @Test
    void ledgerFollowsAnOrder() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 10);
        UUID orderId = checkout(coffee.id(), 3);
        expire(orderId);
        reconciler.runOnce();

        JsonNode view = view(coffee.id());
        assertThat(view.get("available").asInt()).isEqualTo(10);
        assertThat(view.get("reserved").asInt()).isZero();
        var movements = view.get("movements");
        assertThat(movements).hasSize(3);
        assertThat(movement(movements.get(0))).isEqualTo("RELEASED 3 10");
        assertThat(movement(movements.get(1))).isEqualTo("RESERVED -3 7");
        assertThat(movement(movements.get(2))).isEqualTo("SET 10 10");
        assertThat(movements.get(0).get("orderId").asText()).isEqualTo(orderId.toString());

        var mug = CATALOG.add("Caneca", 3500);
        setStock(mug.id(), 5);
        UUID paid = checkout(mug.id(), 2);
        assertThat(view(mug.id()).get("reserved").asInt()).isEqualTo(2);
        assertThat(pay(paid, "k1", card("4111111111111111")).getBody().get("status").asText()).isEqualTo("CONFIRMED");
        JsonNode sold = view(mug.id());
        assertThat(sold.get("sold").asInt()).isEqualTo(2);
        assertThat(sold.get("reserved").asInt()).isZero();
        assertThat(movement(sold.get("movements").get(0))).isEqualTo("SOLD 0 3");
    }

    @Test
    void adjustmentReplaysWithSameKey() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 5);
        var body = Map.of("delta", 4, "reason", "received from supplier");

        var first = adjust(coffee.id(), "k1", body);
        var second = adjust(coffee.id(), "k1", body);

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(first.getBody().get("available").asInt()).isEqualTo(9);
        assertThat(second.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(available(coffee.id())).isEqualTo(9);
        assertThat(movement(view(coffee.id()).get("movements").get(0))).isEqualTo("ADJUSTED 4 9");
        assertThat(view(coffee.id()).get("movements").get(0).get("reason").asText()).isEqualTo("received from supplier");
    }

    @Test
    void sameKeyDifferentBodyConflicts() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 5);
        assertThat(adjust(coffee.id(), "k2", Map.of("delta", 1, "reason", "found")).getStatusCode().value()).isEqualTo(201);
        var conflict = adjust(coffee.id(), "k2", Map.of("delta", -1, "reason", "found"));
        assertThat(conflict.getStatusCode().value()).isEqualTo(409);
        assertThat(conflict.getBody().get("type").asText()).startsWith("https://balaio.dev/problems/");
    }

    @Test
    void writeOffBeyondAvailableIsRefused() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 2);
        checkout(coffee.id(), 1);

        var refused = adjust(coffee.id(), "k3", Map.of("delta", -2, "reason", "damaged"));

        assertThat(refused.getStatusCode().value()).isEqualTo(409);
        assertThat(refused.getBody().get("type").asText()).endsWith("/insufficient-stock");
        assertThat(available(coffee.id())).isEqualTo(1);
        assertThat(view(coffee.id()).get("movements").findValuesAsText("kind")).doesNotContain("ADJUSTED");
        var retry = adjust(coffee.id(), "k3", Map.of("delta", -1, "reason", "damaged"));
        assertThat(retry.getStatusCode().value()).isEqualTo(201);
        assertThat(available(coffee.id())).isZero();
    }

    @Test
    void adjustmentNeedsKeyTokenAndValidBody() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 2);
        assertThat(adjust(coffee.id(), null, Map.of("delta", 1, "reason", "x")).getStatusCode().value()).isEqualTo(400);
        assertThat(adjust(coffee.id(), "k4", Map.of("delta", 0, "reason", "x")).getStatusCode().value()).isEqualTo(422);
        assertThat(adjust(coffee.id(), "k5", Map.of("delta", 1)).getStatusCode().value()).isEqualTo(422);
        assertThat(adjust(UUID.randomUUID(), "k6", Map.of("delta", 1, "reason", "x")).getStatusCode().value()).isEqualTo(422);
        var noToken = api().post().uri("/admin/stock/{p}/adjustments", coffee.id()).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "k7").body(Map.of("delta", 1, "reason", "x")).retrieve().toBodilessEntity();
        assertThat(noToken.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void adjustmentsRecordTheOperator() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        setStock(coffee.id(), 5);
        checkout(coffee.id(), 1);
        assertThat(adjust(coffee.id(), "k8", Map.of("delta", 2, "reason", "found")).getStatusCode().value()).isEqualTo(201);

        var movements = view(coffee.id()).get("movements");
        assertThat(movement(movements.get(0))).isEqualTo("ADJUSTED 2 6");
        assertThat(movements.get(0).get("actor").asText()).isEqualTo("OPERATOR");
        assertThat(movements.get(1).get("kind").asText()).isEqualTo("RESERVED");
        assertThat(movements.get(1).has("actor")).isFalse();
        assertThat(movements.get(2).get("actor").asText()).isEqualTo("OPERATOR");
    }
}
