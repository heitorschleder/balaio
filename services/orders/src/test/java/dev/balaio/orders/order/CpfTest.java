package dev.balaio.orders.order;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CpfTest {

    @ParameterizedTest
    @ValueSource(strings = {"529.982.247-25", "52998224725", " 529.982.247-25 "})
    void acceptsAValidCpfFormattedOrNot(String input) {
        assertThat(Cpf.normalize(input)).contains("52998224725");
    }

    @ParameterizedTest
    @ValueSource(strings = {"111.111.111-11", "529.982.247-26", "5299822472", "529982247250", "abc", "529 982 247 25",
            "52998224725x", ""})
    void rejectsAnythingElse(String input) {
        assertThat(Cpf.normalize(input)).isEmpty();
    }

    @Test
    void rejectsNull() {
        assertThat(Cpf.normalize(null)).isEmpty();
    }
}
