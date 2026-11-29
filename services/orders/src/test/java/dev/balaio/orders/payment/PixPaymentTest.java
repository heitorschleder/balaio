package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PixPaymentTest extends IntegrationTestBase {

    @Test
    void pixChargeReturnsCopyPaste() {
        UUID orderId = order(12990, 1);
        var response = pay(orderId, "k1", pix());

        assertThat(response.getStatusCode().value()).isEqualTo(202);
        assertThat(response.getBody().get("status").asText()).isEqualTo("PAYMENT_PENDING");
        var payment = response.getBody().get("payment");
        assertThat(payment.get("method").asText()).isEqualTo("PIX");
        assertThat(payment.get("status").asText()).isEqualTo("PIX_PENDING");
        assertThat(payment.get("pix").get("copyPaste").asText()).startsWith("00020126");
        var charge = VINTEM.all().getFirst();
        assertThat(charge.amountMinor()).isEqualTo(12990);
        // The charge expires with the order's reservation, not after vintem's default 30 minutes.
        assertThat(Duration.between(charge.createdAt(), charge.pix().expiresAt())).isBetween(
                Duration.ofMinutes(14), Duration.ofMinutes(15));
        // Asking again with the same key shows the same charge.
        var again = pay(orderId, "k1", pix());
        assertThat(again.getStatusCode().value()).isEqualTo(202);
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }
}
