package dev.balaio.catalog.search;

import static dev.balaio.catalog.TestProducts.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestProducts;
import dev.balaio.catalog.TestSellers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"catalog.search.indexer-enabled=true", "catalog.search.indexer-delay=100ms"})
@DirtiesContext // stops this context's indexer so it cannot race tests that drive the indexer by hand
class SearchApiTest extends IntegrationTestBase {

    private static TestSellers.Created a;
    private static TestSellers.Created b;

    @BeforeEach
    void seedOnce() {
        if (a != null) {
            return;
        }
        a = TestSellers.create(api());
        b = TestSellers.create(api());
        TestProducts.create(api(), a, body("S-1", "Cafeteira italiana 6 xícaras", "cozinha", 18990, "ACTIVE"));
        TestProducts.create(api(), a, body("S-2", "Café torrado em grãos 500 g", "cafe", 4590, "ACTIVE"));
        TestProducts.create(api(), a, body("S-3", "Furadeira de impacto 650 W", "ferramentas", 27990, "ACTIVE"));
        TestProducts.create(api(), a, body("S-4", "Moedor de café manual", "cozinha", 12990, "ACTIVE"));
        TestProducts.create(api(), a, body("S-5", "Chaleira em rascunho", "cozinha", 9990, null));
        TestProducts.create(api(), b, body("S-6", "Jogo de chaves de fenda", "ferramentas", 8990, "ACTIVE"));
        TestProducts.create(api(), b, body("S-7", "Cafeteira elétrica 30 xícaras", "cozinha", 35990, "ACTIVE"));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(search("seller=" + a.slug()).get("total").asLong()).isEqualTo(4);
            assertThat(search("seller=" + b.slug()).get("total").asLong()).isEqualTo(2);
        });
    }

    private JsonNode search(String query) {
        var response = api().get().uri("/search?" + query).retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode()).as(query).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private static List<String> titles(JsonNode result) {
        List<String> titles = new ArrayList<>();
        result.get("items").forEach(item -> titles.add(item.get("title").asText()));
        return titles;
    }

    private static long facetCount(JsonNode result, String facet, String key) {
        for (JsonNode value : result.at("/facets/" + facet)) {
            if (value.get("slug").asText().equals(key)) {
                return value.get("count").asLong();
            }
        }
        return 0;
    }

    @Test
    void matchesPortugueseText() {
        assertThat(titles(search("q=cafeteira&seller=" + a.slug()))).containsExactly("Cafeteira italiana 6 xícaras");
        assertThat(titles(search("q=cafeteiras&seller=" + a.slug()))).containsExactly("Cafeteira italiana 6 xícaras");
        assertThat(titles(search("q=cafe&seller=" + a.slug())))
                .contains("Café torrado em grãos 500 g", "Moedor de café manual");
        assertThat(titles(search("q=furadera&seller=" + a.slug()))).containsExactly("Furadeira de impacto 650 W");

        JsonNode item = search("q=furadeira&seller=" + a.slug()).at("/items/0");
        assertThat(item.get("priceMinor").asLong()).isEqualTo(27990);
        assertThat(item.get("currency").asText()).isEqualTo("BRL");
        assertThat(item.at("/category/name").asText()).isEqualTo("Ferramentas");
        assertThat(item.at("/seller/slug").asText()).isEqualTo(a.slug());
        assertThat(item.at("/seller/name").asText()).isEqualTo("Loja " + a.slug());
    }

    @Test
    void draftAndArchivedProductsAreHidden() {
        assertThat(titles(search("seller=" + a.slug()))).doesNotContain("Chaleira em rascunho");

        UUID id = TestProducts.create(api(), b, body("S-8", "Garrafa para arquivar", "esporte", 4990, "ACTIVE"));
        await().atMost(Duration.ofSeconds(30)).until(() -> titles(search("seller=" + b.slug())).contains("Garrafa para arquivar"));
        TestProducts.put(api(), b, id, "\"1\"", body("S-8", "Garrafa para arquivar", "esporte", 4990, "ARCHIVED"));
        await().atMost(Duration.ofSeconds(30)).until(() -> !titles(search("seller=" + b.slug())).contains("Garrafa para arquivar"));
    }

    @Test
    void facetsIgnoreTheirOwnFilter() {
        JsonNode inCozinha = search("category=cozinha&seller=" + a.slug());
        assertThat(titles(inCozinha)).containsExactlyInAnyOrder("Cafeteira italiana 6 xícaras", "Moedor de café manual");
        assertThat(facetCount(inCozinha, "categories", "cozinha")).isEqualTo(2);
        assertThat(facetCount(inCozinha, "categories", "cafe")).isEqualTo(1);
        assertThat(facetCount(inCozinha, "categories", "ferramentas")).isEqualTo(1);
        assertThat(inCozinha.at("/facets/categories").findValuesAsText("name")).contains("Cozinha", "Cafés e chás");

        JsonNode cafeteiras = search("q=cafeteira&category=cozinha&seller=" + a.slug());
        assertThat(titles(cafeteiras)).containsExactly("Cafeteira italiana 6 xícaras");
        assertThat(facetCount(cafeteiras, "sellers", a.slug())).isEqualTo(1);
        assertThat(facetCount(cafeteiras, "sellers", b.slug())).isEqualTo(1);
        assertThat(cafeteiras.at("/facets/sellers").findValuesAsText("name")).contains("Loja " + b.slug());
    }

    @Test
    void filtersSortsAndPages() {
        assertThat(titles(search("minPrice=10000&maxPrice=20000&seller=" + a.slug())))
                .containsExactlyInAnyOrder("Cafeteira italiana 6 xícaras", "Moedor de café manual");

        List<Long> prices = new ArrayList<>();
        search("sort=price_asc&seller=" + a.slug()).get("items").forEach(i -> prices.add(i.get("priceMinor").asLong()));
        assertThat(prices).containsExactly(4590L, 12990L, 18990L, 27990L);

        assertThat(titles(search("sort=newest&seller=" + a.slug()))).containsExactly(
                "Moedor de café manual", "Furadeira de impacto 650 W", "Café torrado em grãos 500 g",
                "Cafeteira italiana 6 xícaras");
        assertThat(titles(search("seller=" + a.slug()))).as("newest is the default without q")
                .first().isEqualTo("Moedor de café manual");

        JsonNode first = search("sort=price_desc&size=2&page=1&seller=" + a.slug());
        JsonNode second = search("sort=price_desc&size=2&page=2&seller=" + a.slug());
        assertThat(first.get("total").asLong()).isEqualTo(4);
        assertThat(first.get("page").asInt()).isEqualTo(1);
        assertThat(first.get("size").asInt()).isEqualTo(2);
        assertThat(titles(first)).containsExactly("Furadeira de impacto 650 W", "Cafeteira italiana 6 xícaras");
        assertThat(titles(second)).containsExactly("Moedor de café manual", "Café torrado em grãos 500 g");
    }

    @Test
    void rejectsInvalidParameters() {
        for (String query : new String[] {"size=51", "size=0", "page=0", "page=51&size=20", "minPrice=5&maxPrice=1",
                "minPrice=-1", "sort=cheap", "q=" + "x".repeat(201), "page=abc"}) {
            var response = api().get().uri("/search?" + query).retrieve().toEntity(JsonNode.class);
            assertThat(response.getStatusCode()).as(query).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(response.getBody().get("type").asText()).endsWith("/validation");
        }
    }

    @Test
    void itemsCarryTheirFirstImageOrNull() {
        UUID cafeteira = jdbc.sql("SELECT id FROM product WHERE sku = 'S-1' AND seller_id = (SELECT id FROM seller WHERE slug = :slug)")
                .param("slug", a.slug()).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO product_image (product_id, position, url, alt) VALUES
                    (:id, 0, '/media/test/cafeteira-1.svg', 'Cafeteira italiana'),
                    (:id, 1, '/media/test/cafeteira-2.svg', 'Cafeteira, detalhe')
                ON CONFLICT DO NOTHING""")
                .param("id", cafeteira).update();

        JsonNode result = search("q=cafeteira&seller=" + a.slug());
        assertThat(result.at("/items/0/image/url").asText()).isEqualTo("/media/test/cafeteira-1.svg");
        assertThat(result.at("/items/0/image/alt").asText()).isEqualTo("Cafeteira italiana");
        assertThat(search("q=furadeira&seller=" + a.slug()).at("/items/0/image").isNull()).isTrue();
    }
}
