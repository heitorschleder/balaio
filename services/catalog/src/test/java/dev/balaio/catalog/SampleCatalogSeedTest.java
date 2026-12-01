package dev.balaio.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * The sample catalog that compose.yaml loads through Flyway. Run as a plain script here: a Flyway run
 * with the seed location would record it in the shared test database and break every other context.
 */
class SampleCatalogSeedTest extends IntegrationTestBase {

    @Autowired
    DataSource dataSource;

    @Test
    void sampleSellersAndProductsLoad() {
        var seed = new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__sample_catalog.sql"));
        seed.execute(dataSource);
        seed.execute(dataSource); // safe to re-run

        assertThat(jdbc.sql("SELECT count(*) FROM seller WHERE name LIKE '%(sample)'").query(Long.class).single())
                .isEqualTo(3L);
        assertThat(jdbc.sql("SELECT count(*) FROM product WHERE id::text LIKE '00000000-0000-4000-b200-%'")
                .query(Long.class).single()).isEqualTo(41L);

        var own = api().get().uri("/seller/products?size=100")
                .header("Authorization", "Bearer bk_test_SampleCasaAromaSandbox0000000001")
                .retrieve().toEntity(JsonNode.class);
        assertThat(own.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(own.getBody().get("items")).hasSize(14);

        JsonNode seller = api().get().uri("/sellers/oficina-norte").retrieve().body(JsonNode.class);
        assertThat(seller.get("activeProducts").asLong()).isEqualTo(12);
    }

    @Test
    void sampleImagesLoadAndAreServed() {
        new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__sample_catalog.sql")).execute(dataSource);
        var images = new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__sample_product_images.sql"));
        images.execute(dataSource);
        images.execute(dataSource); // safe to re-run

        var urls = jdbc.sql("""
                SELECT url FROM product_image
                 WHERE product_id::text LIKE '00000000-0000-4000-b200-%' ORDER BY product_id, position""")
                .query(String.class).list();
        assertThat(urls).hasSize(82);
        assertThat(urls).allMatch(url -> url.startsWith("/media/sample/"));
        for (String url : urls) {
            assertThat(new ClassPathResource("static" + url).exists()).as(url).isTrue();
        }
        var served = api().get().uri(urls.get(0)).retrieve().toEntity(String.class);
        assertThat(served.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(served.getHeaders().getContentType().toString()).startsWith("image/svg+xml");
        assertThat(served.getBody()).contains("Sample image");
    }
}
