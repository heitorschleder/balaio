package dev.balaio.catalog.seller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ApiKeysTest {

    @Test
    void generatedKeysHaveTheSandboxFormat() {
        String key = ApiKeys.generate();
        assertThat(key).matches("bk_test_[A-Za-z0-9]{32}");
        assertThat(ApiKeys.looksValid(key)).isTrue();
        assertThat(ApiKeys.generate()).isNotEqualTo(key);
    }

    @Test
    void rejectsOtherFormats() {
        assertThat(ApiKeys.looksValid("vk_test_" + "a".repeat(32))).isFalse();
        assertThat(ApiKeys.looksValid("bk_test_short")).isFalse();
        assertThat(ApiKeys.looksValid(null)).isFalse();
    }

    @Test
    void hashIsStableHex() {
        String key = ApiKeys.generate();
        assertThat(ApiKeys.hash(key)).matches("[0-9a-f]{64}").isEqualTo(ApiKeys.hash(key));
        assertThat(ApiKeys.hint(key)).isEqualTo(key.substring(key.length() - 4));
    }
}
