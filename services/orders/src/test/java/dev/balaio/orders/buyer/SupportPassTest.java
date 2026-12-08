package dev.balaio.orders.buyer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Prosa's widget reads a signed-in buyer's orders with the session's read-only support pass (ADR 0019). */
class SupportPassTest extends IntegrationTestBase {

    private String placeOrder(String token) {
        var product = CATALOG.add("Café " + UUID.randomUUID(), 2490);
        stock(product.id(), 10);
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, product.id(), 1);
        return api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token).body(TestCarts.buyer()).retrieve().body(JsonNode.class)
                .get("id").asText();
    }

    private ResponseEntity<JsonNode> supportOrders(String pass) {
        return api().get().uri("/support/orders").header("Authorization", "Bearer " + pass).retrieve()
                .toEntity(JsonNode.class);
    }

    @Test
    void passListsTheBuyersOrdersNewestFirst() {
        JsonNode buyer = Buyers.newBuyer(api());
        String older = placeOrder(buyer.get("token").asText());
        String newer = placeOrder(buyer.get("token").asText());

        var response = supportOrders(buyer.get("supportPass").asText());

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("buyerName").asText()).isEqualTo("Ana Souza");
        JsonNode orders = response.getBody().get("orders");
        assertThat(orders).hasSize(2);
        assertThat(orders.get(0).get("id").asText()).isEqualTo(newer);
        assertThat(orders.get(1).get("id").asText()).isEqualTo(older);
        // The same view as GET /orders/{id}.
        assertThat(orders.get(0).get("lines")).hasSize(1);
        assertThat(orders.get(0).get("status").asText()).isEqualTo("AWAITING_PAYMENT");
    }

    @Test
    void atMostFiveOrders() {
        JsonNode buyer = Buyers.newBuyer(api());
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(placeOrder(buyer.get("token").asText()));
        }

        JsonNode orders = supportOrders(buyer.get("supportPass").asText()).getBody().get("orders");

        assertThat(orders).hasSize(5);
        assertThat(orders.get(0).get("id").asText()).isEqualTo(ids.get(5));
    }

    @Test
    void passStopsWorkingAfterSignOut() {
        JsonNode buyer = Buyers.newBuyer(api());
        api().delete().uri("/buyers/sessions/current").header("Authorization", "Bearer " + buyer.get("token").asText())
                .retrieve().toBodilessEntity();

        assertThat(supportOrders(buyer.get("supportPass").asText()).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void sessionTokenIsNotAPass() {
        JsonNode buyer = Buyers.newBuyer(api());

        assertThat(supportOrders(buyer.get("token").asText()).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void passIsNotASession() {
        JsonNode buyer = Buyers.newBuyer(api());

        assertThat(Buyers.me(api(), buyer.get("supportPass").asText()).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void expiredPassIs401() {
        JsonNode buyer = Buyers.newBuyer(api());
        jdbc.sql("UPDATE buyer_session SET expires_at = now() - interval '1 second' WHERE support_pass_hash = :h")
                .param("h", BuyerTokens.hash(buyer.get("supportPass").asText())).update();

        assertThat(supportOrders(buyer.get("supportPass").asText()).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void noOrdersIsAnEmptyList() {
        JsonNode buyer = Buyers.newBuyer(api());

        assertThat(supportOrders(buyer.get("supportPass").asText()).getBody().get("orders")).isEmpty();
    }
}
