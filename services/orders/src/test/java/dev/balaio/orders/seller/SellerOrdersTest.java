package dev.balaio.orders.seller;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.FakeCatalog;
import dev.balaio.orders.IntegrationTestBase;
import dev.vintem.sdk.webhook.WebhookEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class SellerOrdersTest extends IntegrationTestBase {

    private static String newKey() {
        return "bk_test_" + UUID.randomUUID().toString().replace("-", "");
    }

    private record TestSeller(String key, FakeCatalog.Seller seller) {}

    private static TestSeller seller(String name) {
        String key = newKey();
        return new TestSeller(key, CATALOG.addSeller(key, name));
    }

    private FakeCatalog.Product product(TestSeller s, String title, long price) {
        var product = CATALOG.add(title, price, s.seller().id(), s.seller().name());
        stock(product.id(), 50);
        return product;
    }

    /** Checks out a cart holding {@code quantity} of each product; returns the order id. */
    private UUID orderOf(Map<FakeCatalog.Product, Integer> items) {
        UUID cart = newCart(api());
        items.forEach((product, quantity) -> setItem(api(), cart, product.id(), quantity));
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(buyer()).retrieve().body(JsonNode.class);
        return UUID.fromString(order.get("id").asText());
    }

    private ResponseEntity<JsonNode> list(String key, String query) {
        var request = api().get().uri("/seller/orders" + query);
        if (key != null) {
            request = request.header("Authorization", "Bearer " + key);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    private static List<String> ids(JsonNode page) {
        var ids = new ArrayList<String>();
        page.get("items").forEach(item -> ids.add(item.get("id").asText()));
        return ids;
    }

    @Test
    void listsOnlyOrdersWithTheSellersProducts() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        UUID mine = orderOf(Map.of(product(a, "Café", 4590), 1));
        UUID theirs = orderOf(Map.of(product(b, "Caneca", 3500), 1));

        var response = list(a.key(), "");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(ids(response.getBody())).containsExactly(mine.toString()).doesNotContain(theirs.toString());
        assertThat(response.getBody().get("page").asInt()).isEqualTo(1);
        assertThat(response.getBody().get("size").asInt()).isEqualTo(20);
    }

    @Test
    void mixedOrderShowsOnlyOwnLines() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        var coffee = product(a, "Café", 4590);
        orderOf(Map.of(coffee, 2, product(b, "Caneca", 3500), 1));

        JsonNode forA = list(a.key(), "").getBody().get("items").get(0);
        JsonNode forB = list(b.key(), "").getBody().get("items").get(0);

        assertThat(forA.get("lines")).hasSize(1);
        assertThat(forA.get("lines").get(0).get("title").asText()).isEqualTo("Café");
        assertThat(forA.get("lines").get(0).get("productId").asText()).isEqualTo(coffee.id().toString());
        assertThat(forA.get("lines").get(0).get("lineTotalMinor").asLong()).isEqualTo(9180);
        assertThat(forA.get("subtotalMinor").asLong()).isEqualTo(9180);
        assertThat(forA.get("currency").asText()).isEqualTo("BRL");
        assertThat(forA.has("totalMinor")).isFalse();
        assertThat(forB.get("lines")).hasSize(1);
        assertThat(forB.get("subtotalMinor").asLong()).isEqualTo(3500);
    }

    @Test
    void newestFirstAndPaged() {
        var a = seller("Loja A (sample)");
        var coffee = product(a, "Café", 4590);
        UUID first = orderOf(Map.of(coffee, 1));
        UUID second = orderOf(Map.of(coffee, 1));
        UUID third = orderOf(Map.of(coffee, 1));

        assertThat(ids(list(a.key(), "?size=2").getBody())).containsExactly(third.toString(), second.toString());
        assertThat(ids(list(a.key(), "?size=2&page=2").getBody())).containsExactly(first.toString());
    }

    @Test
    void filtersByStatus() {
        var a = seller("Loja A (sample)");
        var coffee = product(a, "Café", 4590);
        UUID kept = orderOf(Map.of(coffee, 1));
        UUID cancelled = orderOf(Map.of(coffee, 1));
        api().post().uri("/orders/{id}/cancel", cancelled).retrieve().toBodilessEntity();

        assertThat(ids(list(a.key(), "?status=CANCELLED").getBody())).containsExactly(cancelled.toString());
        assertThat(ids(list(a.key(), "?status=AWAITING_PAYMENT").getBody())).containsExactly(kept.toString());
        assertThat(list(a.key(), "?status=CANCELLED").getBody().get("items").get(0).get("status").asText())
                .isEqualTo("CANCELLED");
    }

    @Test
    void refundedOrderShowsStatusAndAmount() {
        var a = seller("Loja R (sample)");
        var coffee = product(a, "Café", 4000);
        UUID partly = orderOf(Map.of(coffee, 1));
        UUID refunded = orderOf(Map.of(coffee, 1));
        UUID untouched = orderOf(Map.of(coffee, 1));
        for (UUID id : List.of(partly, refunded)) {
            assertThat(pay(id, "k1", pix()).getStatusCode().value()).isEqualTo(202);
            var paid = VINTEM.payPix(VINTEM.all().getLast().id());
            sendWebhook(WebhookEvent.PAYMENT_CAPTURED, paid);
            sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), id.equals(partly) ? 1500 : 4000));
        }

        JsonNode all = list(a.key(), "").getBody().get("items");
        assertThat(ids(list(a.key(), "?status=REFUNDED").getBody())).containsExactly(refunded.toString());
        for (JsonNode order : all) {
            String id = order.get("id").asText();
            if (id.equals(partly.toString())) {
                assertThat(order.get("status").asText()).isEqualTo("CONFIRMED");
                assertThat(order.get("refundedMinor").asLong()).isEqualTo(1500);
            } else if (id.equals(refunded.toString())) {
                assertThat(order.get("status").asText()).isEqualTo("REFUNDED");
                assertThat(order.get("refundedMinor").asLong()).isEqualTo(4000);
            } else if (id.equals(untouched.toString())) {
                assertThat(order.has("refundedMinor")).isFalse();
            }
        }
    }

    @Test
    void rejectsBadPaging() {
        var a = seller("Loja A (sample)");

        for (String query : List.of("?size=101", "?size=0", "?page=0", "?status=NOPE", "?page=x")) {
            var response = list(a.key(), query);
            assertThat(response.getStatusCode().value()).as(query).isEqualTo(422);
            assertThat(response.getBody().get("type").asText()).as(query).endsWith("/validation");
        }
    }

    @Test
    void showsBuyerNameAndCityButNoContactDetails() {
        var a = seller("Loja A (sample)");
        orderOf(Map.of(product(a, "Café", 4590), 1));

        JsonNode order = list(a.key(), "").getBody().get("items").get(0);

        assertThat(order.get("buyerName").asText()).isEqualTo("Ana Lima");
        assertThat(order.get("destination").get("city").asText()).isEqualTo("Curitiba");
        assertThat(order.get("destination").get("state").asText()).isEqualTo("PR");
        assertThat(order.get("createdAt").asText()).isNotBlank();
        assertThat(order.toString()).doesNotContain("ana@example.com").doesNotContain("Rua das Flores");
    }

    @Test
    void emptyListForASellerWithNoOrders() {
        var response = list(seller("Loja C (sample)").key(), "");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("items")).isEmpty();
    }
}
