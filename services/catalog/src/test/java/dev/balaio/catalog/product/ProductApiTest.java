package dev.balaio.catalog.product;

import static dev.balaio.catalog.TestProducts.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestProducts;
import dev.balaio.catalog.TestSellers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ProductApiTest extends IntegrationTestBase {

    private static String type(ResponseEntity<JsonNode> response) {
        return response.getBody().get("type").asText();
    }

    private long outboxGeneration(UUID productId) {
        return jdbc.sql("SELECT generation FROM search_outbox WHERE product_id = :id").param("id", productId)
                .query(Long.class).single();
    }

    private ResponseEntity<JsonNode> getOwn(TestSellers.Created seller, UUID id) {
        return api().get().uri("/seller/products/{id}", id).header("Authorization", seller.bearer())
                .retrieve().toEntity(JsonNode.class);
    }

    private ResponseEntity<JsonNode> getPublic(UUID id) {
        return api().get().uri("/products/{id}", id).retrieve().toEntity(JsonNode.class);
    }

    @Test
    void sellerCreatesProductAsDraft() {
        var seller = TestSellers.create(api());
        var created = TestProducts.post(api(), seller, body("CAF-001", "Cafeteira italiana 6 xícaras", "cozinha", 18990, null));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getHeaders().getETag()).isEqualTo("\"1\"");
        JsonNode product = created.getBody();
        UUID id = UUID.fromString(product.get("id").asText());
        assertThat(created.getHeaders().getLocation()).hasToString("/seller/products/" + id);
        assertThat(product.get("status").asText()).isEqualTo("DRAFT");
        assertThat(product.get("priceMinor").asLong()).isEqualTo(18990);
        assertThat(product.get("version").asLong()).isEqualTo(1);
        assertThat(outboxGeneration(id)).isEqualTo(1);
    }

    @Test
    void skuIsUniquePerSeller() {
        var seller = TestSellers.create(api());
        UUID first = TestProducts.create(api(), seller, body("SKU-1", "Moedor manual", "cozinha", 9900, null));

        var duplicate = TestProducts.post(api(), seller, body("SKU-1", "Moedor manual", "cozinha", 9900, null));
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(type(duplicate)).endsWith("/duplicate-sku");
        assertThat(duplicate.getBody().get("detail").asText()).contains(first.toString());

        var other = TestSellers.create(api());
        assertThat(TestProducts.post(api(), other, body("SKU-1", "Moedor manual", "cozinha", 9900, null)).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void invalidProductsAreRejected() {
        var seller = TestSellers.create(api());
        var unknownCategory = TestProducts.post(api(), seller, body("A-1", "Produto", "nope", 100, null));
        assertThat(unknownCategory.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(type(unknownCategory)).endsWith("/unknown-category");

        var usd = TestProducts.post(api(), seller, body("A-2", "Produto", "casa", 100, null).put("currency", "USD"));
        assertThat(usd.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(type(usd)).endsWith("/unsupported-currency");

        for (ObjectNode bad : new ObjectNode[] {
                body("A-3", "Produto", "casa", 0, null),
                body("a b", "Produto", "casa", 100, null),
                body("A-4", "x", "casa", 100, null),
                body("A-5", "Produto", "casa", 100, null).put("priceMinor", 10.5)}) {
            var response = TestProducts.post(api(), seller, bad);
            assertThat(response.getStatusCode()).as(bad.toString()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(type(response)).endsWith("/validation");
        }
    }

    @Test
    void updatesNeedTheCurrentVersion() {
        var seller = TestSellers.create(api());
        UUID id = TestProducts.create(api(), seller, body("UPD-1", "Chaleira elétrica", "cozinha", 15900, null));
        var update = body("UPD-1", "Chaleira elétrica 1,7 L", "cozinha", 14990, "ACTIVE");

        var missing = TestProducts.put(api(), seller, id, null, update);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_REQUIRED);
        assertThat(type(missing)).endsWith("/precondition-required");

        var stale = TestProducts.put(api(), seller, id, "\"9\"", update);
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_FAILED);
        assertThat(type(stale)).endsWith("/version-mismatch");
        assertThat(stale.getBody().get("detail").asText()).contains("1");

        var ok = TestProducts.put(api(), seller, id, "\"1\"", update);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ok.getHeaders().getETag()).isEqualTo("\"2\"");
        assertThat(ok.getBody().get("title").asText()).isEqualTo("Chaleira elétrica 1,7 L");
        assertThat(ok.getBody().get("status").asText()).isEqualTo("ACTIVE");
        assertThat(outboxGeneration(id)).isEqualTo(2);

        var skuChange = TestProducts.put(api(), seller, id, "\"2\"", body("OTHER", "Chaleira", "cozinha", 100, null));
        assertThat(skuChange.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(type(skuChange)).endsWith("/validation");

        assertThat(getOwn(seller, id).getHeaders().getETag()).isEqualTo("\"2\"");
    }

    @Test
    void sellersCannotSeeEachOthersProducts() {
        var owner = TestSellers.create(api());
        var other = TestSellers.create(api());
        UUID id = TestProducts.create(api(), owner, body("OWN-1", "Garrafa térmica", "cozinha", 7990, null));

        var read = getOwn(other, id);
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(type(read)).endsWith("/not-found");
        var write = TestProducts.put(api(), other, id, "\"1\"", body("OWN-1", "Garrafa", "cozinha", 1, null));
        assertThat(write.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(getOwn(owner, id).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void onlyActiveProductsArePublic() {
        var seller = TestSellers.create(api());
        UUID id = TestProducts.create(api(), seller, body("PUB-1", "Prensa francesa 600 ml", "cozinha", 8990, null));
        assertThat(getPublic(id).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        TestProducts.put(api(), seller, id, "\"1\"", body("PUB-1", "Prensa francesa 600 ml", "cozinha", 8990, "ACTIVE"));
        var active = getPublic(id);
        assertThat(active.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(active.getBody().at("/category/name").asText()).isEqualTo("Cozinha");
        assertThat(active.getBody().at("/seller/slug").asText()).isEqualTo(seller.slug());
        assertThat(active.getBody().has("version")).isFalse();
        assertThat(active.getBody().has("status")).isFalse();
        assertThat(api().get().uri("/sellers/" + seller.slug()).retrieve().body(JsonNode.class)
                .get("activeProducts").asLong()).isEqualTo(1);

        TestProducts.put(api(), seller, id, "\"2\"", body("PUB-1", "Prensa francesa 600 ml", "cozinha", 8990, "ARCHIVED"));
        assertThat(getPublic(id).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void sellerListsOwnProductsNewestFirst() {
        var seller = TestSellers.create(api());
        UUID draft = TestProducts.create(api(), seller, body("L-1", "Caneca esmaltada", "cozinha", 3990, null));
        UUID older = TestProducts.create(api(), seller, body("L-2", "Caneca de vidro", "cozinha", 2990, "ACTIVE"));
        UUID newer = TestProducts.create(api(), seller, body("L-3", "Caneca térmica", "cozinha", 5990, "ACTIVE"));

        JsonNode all = api().get().uri("/seller/products").header("Authorization", seller.bearer())
                .retrieve().body(JsonNode.class);
        assertThat(all.get("items")).hasSize(3);
        assertThat(all.at("/items/2/id").asText()).isEqualTo(draft.toString());

        JsonNode active = api().get().uri("/seller/products?status=ACTIVE").header("Authorization", seller.bearer())
                .retrieve().body(JsonNode.class);
        assertThat(active.get("items")).hasSize(2);
        assertThat(active.at("/items/0/id").asText()).isEqualTo(newer.toString());
        assertThat(active.at("/items/1/id").asText()).isEqualTo(older.toString());

        var badSize = api().get().uri("/seller/products?size=0").header("Authorization", seller.bearer())
                .retrieve().toEntity(JsonNode.class);
        assertThat(badSize.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void categoriesAreListedInOrder() {
        JsonNode categories = api().get().uri("/categories").retrieve().body(JsonNode.class);
        assertThat(categories).hasSize(8);
        assertThat(categories.at("/0/slug").asText()).isEqualTo("cafe");
        assertThat(categories.at("/0/name").asText()).isEqualTo("Cafés e chás");
    }

    @Test
    void publicProductListsItsImagesInPositionOrder() {
        var seller = TestSellers.create(api());
        UUID withImages = TestProducts.create(api(), seller, body("IMG-1", "Bule de ágata 1 L", "cozinha", 6990, "ACTIVE"));
        UUID without = TestProducts.create(api(), seller, body("IMG-2", "Bule sem foto", "cozinha", 6990, "ACTIVE"));
        jdbc.sql("""
                INSERT INTO product_image (product_id, position, url, alt) VALUES
                    (:id, 1, '/media/test/bule-2.svg', 'Bule, detalhe'),
                    (:id, 0, '/media/test/bule-1.svg', 'Bule de ágata')""")
                .param("id", withImages).update();

        JsonNode images = getPublic(withImages).getBody().get("images");
        assertThat(images).hasSize(2);
        assertThat(images.get(0).get("url").asText()).isEqualTo("/media/test/bule-1.svg");
        assertThat(images.get(0).get("alt").asText()).isEqualTo("Bule de ágata");
        assertThat(images.get(1).get("url").asText()).isEqualTo("/media/test/bule-2.svg");
        assertThat(getPublic(without).getBody().get("images")).isEmpty();
    }

    @Test
    void imageUrlsMustBeMediaPaths() {
        var seller = TestSellers.create(api());
        UUID id = TestProducts.create(api(), seller, body("IMG-3", "Bule", "cozinha", 6990, null));
        assertThatThrownBy(() -> jdbc.sql(
                        "INSERT INTO product_image (product_id, position, url, alt) VALUES (:id, 0, 'https://evil.example/x.svg', 'x')")
                .param("id", id).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sellerSummaryCountsOwnProductsByStatus() {
        var seller = TestSellers.create(api());
        var other = TestSellers.create(api());
        TestProducts.create(api(), seller, body("SUM-1", "Rascunho", "casa", 1000, null));
        TestProducts.create(api(), seller, body("SUM-2", "À venda", "casa", 1000, "ACTIVE"));
        TestProducts.create(api(), seller, body("SUM-3", "Arquivado", "casa", 1000, "ARCHIVED"));
        TestProducts.create(api(), other, body("SUM-4", "De outra loja", "casa", 1000, "ACTIVE"));

        var summary = api().get().uri("/seller/products/summary").header("Authorization", seller.bearer())
                .retrieve().toEntity(JsonNode.class);
        assertThat(summary.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(summary.getBody().get("active").asLong()).isEqualTo(1);
        assertThat(summary.getBody().get("draft").asLong()).isEqualTo(1);
        assertThat(summary.getBody().get("archived").asLong()).isEqualTo(1);

        var anonymous = api().get().uri("/seller/products/summary").retrieve().toEntity(JsonNode.class);
        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
