package dev.balaio.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogApplicationTest extends IntegrationTestBase {

    @Test
    void contextLoadsAndMigrates() {
        assertThat(jdbc.sql("select count(*) from category").query(Long.class).single()).isEqualTo(8L);
    }
}
