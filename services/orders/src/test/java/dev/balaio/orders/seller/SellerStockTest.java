package dev.balaio.orders.seller;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.FakeCatalog;
import dev.balaio.orders.IntegrationTestBase;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** A seller reads and adjusts the stock of its own products, and only those. */
class SellerStockTest extends IntegrationTestBase {

    record TestSeller(String key, FakeCatalog.Seller seller) {}

    static TestSeller seller(String name) {
        String key = "bk_test_" + UUID.randomUUID().toString().replace("-", "");
        return new TestSeller(key, CATALOG.addSeller(key, name));
    }

    ResponseEntity<JsonNode> get(TestSeller s, String path) {
        return api().get().uri(path).header("Authorization", "Bearer " + s.key()).retrieve().toEntity(JsonNode.class);
    }

    ResponseEntity<JsonNode> adjust(TestSeller s, UUID product, String key, int delta, String reason) {
        return api().post().uri("/seller/stock/{p}/adjustments", product).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + s.key()).header("Idempotency-Key", key)
                .body(Map.of("delta", delta, "reason", reason)).retrieve().toEntity(JsonNode.class);
    }

    void checkout(UUID product, int quantity) {
        UUID cart = newCart(api());
        setItem(api(), cart, product, quantity);
        var response = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(buyer()).retrieve().toBodilessEntity();
        assertThat(response.getStatusCode().value()).isEqualTo(201);
    }

    static JsonNode item(JsonNode page, UUID product) {
        for (JsonNode item : page.get("items")) {
            if (item.get("productId").asText().equals(product.toString())) {
                return item;
            }
        }
        throw new AssertionError("no item for " + product + " in " + page);
    }

    @Test
    void listShowsOwnProductsWithLevels() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        var grinder = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        var press = CATALOG.addFor(a.seller(), "Prensa francesa", "DRAFT");
        CATALOG.addFor(b.seller(), "Chaleira", "ACTIVE");
        stock(grinder.id(), 10);
        checkout(grinder.id(), 3);

        var response = get(a, "/seller/stock?page=1&size=20");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode page = response.getBody();
        assertThat(page.get("items")).hasSize(2);
        JsonNode g = item(page, grinder.id());
        assertThat(g.get("sku").asText()).isEqualTo(grinder.sku());
        assertThat(g.get("title").asText()).isEqualTo("Moedor");
        assertThat(g.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(g.get("onHand").asInt()).isEqualTo(10);
        assertThat(g.get("reserved").asInt()).isEqualTo(3);
        assertThat(g.get("available").asInt()).isEqualTo(7);
        assertThat(g.get("sold").asInt()).isZero();
        JsonNode p = item(page, press.id());
        assertThat(p.get("status").asText()).isEqualTo("DRAFT");
        assertThat(p.get("onHand").asInt()).isZero();
        assertThat(p.get("available").asInt()).isZero();
        assertThat(get(a, "/seller/stock?size=101").getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void summaryCountsOutOfStockActiveOnly() {
        var a = seller("Loja A (sample)");
        var empty = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        var draft = CATALOG.addFor(a.seller(), "Prensa francesa", "DRAFT");
        var stocked = CATALOG.addFor(a.seller(), "Caneca", "ACTIVE");
        stock(empty.id(), 0);
        stock(draft.id(), 0);
        stock(stocked.id(), 5);
        checkout(stocked.id(), 2);

        JsonNode summary = get(a, "/seller/stock/summary").getBody();

        assertThat(summary.get("products").asInt()).isEqualTo(3);
        assertThat(summary.get("outOfStock").asInt()).isEqualTo(1);
        assertThat(summary.get("unitsAvailable").asInt()).isEqualTo(3);
        assertThat(summary.get("unitsReserved").asInt()).isEqualTo(2);
    }

    @Test
    void detailOfAnotherSellersProductIs404() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        var theirs = CATALOG.addFor(b.seller(), "Chaleira", "ACTIVE");
        stock(theirs.id(), 4);

        var response = get(a, "/seller/stock/" + theirs.id());

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().get("type").asText()).endsWith("/not-found");
    }

    @Test
    void adjustingAnotherSellersProductIs404AndWritesNothing() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        var theirs = CATALOG.addFor(b.seller(), "Chaleira", "ACTIVE");
        stock(theirs.id(), 4);

        assertThat(adjust(a, theirs.id(), "k1", -4, "mine now").getStatusCode().value()).isEqualTo(404);
        assertThat(adjust(a, theirs.id(), "k2", 6, "mine now").getStatusCode().value()).isEqualTo(404);

        assertThat(available(theirs.id())).isEqualTo(4);
        assertThat(jdbc.sql("SELECT count(*) FROM stock_movement WHERE product_id = :p").param("p", theirs.id())
                .query(Integer.class).single()).isZero();
    }

    @Test
    void receiveThenWriteOff() {
        var a = seller("Loja A (sample)");
        var draft = CATALOG.addFor(a.seller(), "Prensa francesa", "DRAFT");

        JsonNode before = get(a, "/seller/stock/" + draft.id()).getBody();
        assertThat(before.get("available").asInt()).isZero();
        assertThat(before.get("movements")).isEmpty();

        var received = adjust(a, draft.id(), UUID.randomUUID().toString(), 5, "delivery from roaster");
        assertThat(received.getStatusCode().value()).isEqualTo(201);
        assertThat(received.getBody().get("available").asInt()).isEqualTo(5);
        assertThat(received.getBody().get("title").asText()).isEqualTo("Prensa francesa");

        var written = adjust(a, draft.id(), UUID.randomUUID().toString(), -2, "  damaged in transit ");
        assertThat(written.getBody().get("available").asInt()).isEqualTo(3);

        JsonNode detail = get(a, "/seller/stock/" + draft.id()).getBody();
        assertThat(detail.get("onHand").asInt()).isEqualTo(3);
        JsonNode newest = detail.get("movements").get(0);
        assertThat(newest.get("kind").asText()).isEqualTo("ADJUSTED");
        assertThat(newest.get("delta").asInt()).isEqualTo(-2);
        assertThat(newest.get("availableAfter").asInt()).isEqualTo(3);
        assertThat(newest.get("reason").asText()).isEqualTo("damaged in transit");
        assertThat(newest.get("actor").asText()).isEqualTo("SELLER");
        assertThat(detail.get("movements")).hasSize(2);
    }

    @Test
    void sameKeyAppliesOnce() {
        var a = seller("Loja A (sample)");
        var grinder = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        stock(grinder.id(), 1);

        var first = adjust(a, grinder.id(), "same", 4, "delivery");
        var second = adjust(a, grinder.id(), "same", 4, "delivery");

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(available(grinder.id())).isEqualTo(5);
        assertThat(adjust(a, grinder.id(), "same", 3, "delivery").getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void keysAreScopedPerSeller() {
        var a = seller("Loja A (sample)");
        var b = seller("Loja B (sample)");
        var mine = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        var theirs = CATALOG.addFor(b.seller(), "Chaleira", "ACTIVE");

        assertThat(adjust(a, mine.id(), "shared-key", 2, "delivery").getStatusCode().value()).isEqualTo(201);
        assertThat(adjust(b, theirs.id(), "shared-key", 2, "delivery").getStatusCode().value()).isEqualTo(201);

        assertThat(available(theirs.id())).isEqualTo(2);
    }

    @Test
    void writeOffBeyondAvailableIs409() {
        var a = seller("Loja A (sample)");
        var grinder = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        stock(grinder.id(), 5);
        checkout(grinder.id(), 3);

        var refused = adjust(a, grinder.id(), "k", -3, "damaged");

        assertThat(refused.getStatusCode().value()).isEqualTo(409);
        assertThat(refused.getBody().get("type").asText()).endsWith("/insufficient-stock");
        assertThat(available(grinder.id())).isEqualTo(2);
    }

    @Test
    void invalidAdjustmentsAreRefused() {
        var a = seller("Loja A (sample)");
        var grinder = CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        assertThat(adjust(a, grinder.id(), "k0", 0, "x").getStatusCode().value()).isEqualTo(422);
        assertThat(adjust(a, grinder.id(), "k1", 1, " ").getStatusCode().value()).isEqualTo(422);
        var noKey = api().post().uri("/seller/stock/{p}/adjustments", grinder.id()).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + a.key()).body(Map.of("delta", 1, "reason", "x"))
                .retrieve().toBodilessEntity();
        assertThat(noKey.getStatusCode().value()).isEqualTo(400);
        var noAuth = api().get().uri("/seller/stock").retrieve().toBodilessEntity();
        assertThat(noAuth.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void catalogDownIs503() {
        var a = seller("Loja A (sample)");
        CATALOG.addFor(a.seller(), "Moedor", "ACTIVE");
        assertThat(get(a, "/seller/stock").getStatusCode().value()).isEqualTo(200);
        CATALOG.down(true);

        var response = get(a, "/seller/stock");

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody().get("type").asText()).endsWith("/catalog-unavailable");
    }
}
