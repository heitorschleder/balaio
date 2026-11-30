package dev.balaio.shipping.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TrackingCodesTest {

    @Test
    void formatAndAlphabet() {
        for (int i = 0; i < 1000; i++) {
            String code = TrackingCodes.generate();
            assertThat(TrackingCodes.looksValid(code)).as(code).isTrue();
            assertThat(code.substring(2)).doesNotContain("0", "O", "1", "I");
        }
        assertThat(TrackingCodes.looksValid("BL2345678OAB")).isFalse();
        assertThat(TrackingCodes.looksValid("bl23456789AB")).isFalse();
        assertThat(TrackingCodes.looksValid(null)).isFalse();
    }
}
