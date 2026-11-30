package dev.balaio.shipping.courier;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SampleCourierSeedTest {

    @Test
    void seededHashMatchesTheDocumentedKey() throws Exception {
        String seed = new String(getClass().getResourceAsStream("/db/seed/R__sample_courier.sql").readAllBytes());
        String key = "ck_test_SampleCourierJoaoSandbox00000001";
        assertThat(CourierKeys.looksValid(key)).isTrue();
        assertThat(seed).contains(CourierKeys.hash(key)).contains("'" + CourierKeys.hint(key) + "'");
    }
}
