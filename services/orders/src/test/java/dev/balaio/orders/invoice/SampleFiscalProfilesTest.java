package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** The seed compose loads (db/seed) applies on the current schema, twice, without touching a stored issuer. */
class SampleFiscalProfilesTest extends IntegrationTestBase {

    private static final UUID CASA_AROMA = UUID.fromString("00000000-0000-4000-b000-000000000001");

    @Autowired
    DataSource dataSource;

    @Test
    void seedLoadsAndKeepsAStoredIssuer() {
        var seed = new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__sample_fiscal_profiles.sql"));
        seed.setSqlScriptEncoding("UTF-8");
        seed.execute(dataSource);
        UUID issuer = UUID.randomUUID();
        jdbc.sql("UPDATE seller_fiscal_profile SET talao_issuer_id = :i WHERE seller_id = :s")
                .param("i", issuer).param("s", CASA_AROMA).update();

        seed.execute(dataSource);

        assertThat(jdbc.sql("SELECT count(*) FROM seller_fiscal_profile WHERE seller_id::text LIKE '00000000-0000-4000-b000-00000000000_'")
                .query(Integer.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT talao_issuer_id FROM seller_fiscal_profile WHERE seller_id = :s")
                .param("s", CASA_AROMA).query(UUID.class).single()).isEqualTo(issuer);
        jdbc.sql("UPDATE seller_fiscal_profile SET talao_issuer_id = NULL WHERE seller_id = :s")
                .param("s", CASA_AROMA).update();
    }
}
