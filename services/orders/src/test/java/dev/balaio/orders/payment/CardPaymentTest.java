package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class CardPaymentTest extends IntegrationTestBase {

    private static final String APPROVED = "4111111111111111";
    private static final String DECLINED = "4000000000070005";

    private String reservation(UUID orderId) {
        return jdbc.sql("SELECT status FROM reservation WHERE order_id = :o").param("o", orderId).query(String.class).single();
    }

    @Test
    void approvedCardConfirmsOrder() {
        UUID orderId = order(4590, 2);
        var response = pay(orderId, "k1", card(APPROVED));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(response.getBody().get("payment").get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(response.getBody().get("payment").get("method").asText()).isEqualTo("CARD");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.captures()).isEqualTo(1);
        var payment = VINTEM.all().getFirst();
        assertThat(payment.amountMinor()).isEqualTo(9180);
        assertThat(payment.currency()).isEqualTo("BRL");
        assertThat(payment.description()).startsWith("Balaio order " + orderId);
        assertThat(reservation(orderId)).isEqualTo("COMMITTED");
        // The card number is never stored.
        String stored = jdbc.sql("SELECT row_to_json(a)::text FROM payment_attempt a WHERE order_id = :o")
                .param("o", orderId).query(String.class).single();
        assertThat(stored).doesNotContain(APPROVED);
    }

    @Test
    void declineThenOtherCardConfirms() {
        UUID orderId = order(4590, 1);
        var declined = pay(orderId, "k1", card(DECLINED));
        assertThat(declined.getStatusCode().value()).isEqualTo(402);
        assertThat(declined.getBody().get("type").asText()).endsWith("/payment-declined");
        assertThat(declined.getBody().get("detail").asText()).contains("do_not_honor");
        JsonNode order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("AWAITING_PAYMENT");
        assertThat(order.get("declineReason").asText()).isEqualTo("do_not_honor");

        var approved = pay(orderId, "k2", card(APPROVED));
        assertThat(approved.getStatusCode().value()).isEqualTo(200);
        assertThat(approved.getBody().get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(approved.getBody().has("declineReason")).isFalse();
    }

    @Test
    void sameKeyTwiceChargesOnce() {
        UUID orderId = order(4590, 1);
        pay(orderId, "k1", card(APPROVED));
        var again = pay(orderId, "k1", card(APPROVED));
        assertThat(again.getStatusCode().value()).isEqualTo(200);
        assertThat(again.getBody().get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.captures()).isEqualTo(1);
    }

    @Test
    void sameKeyRepeatsTheDecline() {
        UUID orderId = order(4590, 1);
        pay(orderId, "k1", card(DECLINED));
        assertThat(pay(orderId, "k1", card(DECLINED)).getStatusCode().value()).isEqualTo(402);
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void sameKeyDifferentCardConflicts() {
        UUID orderId = order(4590, 1);
        // Vintem is down for the first try, so the attempt stays open and the key is resent.
        VINTEM.down(true);
        assertThat(pay(orderId, "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(503);
        VINTEM.down(false);
        pay(orderId, "k1", card(APPROVED));
        var other = pay(orderId, "k1", card("5555555555554444"));
        assertThat(other.getStatusCode().value()).isIn(200, 409);
        var otherMethod = pay(orderId, "k1", pix());
        assertThat(otherMethod.getStatusCode().value()).isEqualTo(409);
        assertThat(otherMethod.getBody().get("type").asText()).endsWith("/idempotency-conflict");
    }

    @Test
    void sameKeyDifferentCardWhileOpenConflicts() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        assertThat(pay(orderId, "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(202);
        var other = pay(orderId, "k1", card("5555555555554444"));
        assertThat(other.getStatusCode().value()).isEqualTo(409);
        assertThat(other.getBody().get("type").asText()).endsWith("/idempotency-conflict");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void doubleClickInParallel() throws Exception {
        UUID orderId = order(4590, 1);
        var start = new CountDownLatch(1);
        List<Future<ResponseEntity<JsonNode>>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return pay(orderId, "same-key", card(APPROVED));
                }));
            }
            start.countDown();
        }
        for (var result : results) {
            assertThat(result.get().getStatusCode().value()).isIn(200, 409);
        }
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.captures()).isEqualTo(1);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void newKeyWhilePendingRejected() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        assertThat(pay(orderId, "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(202);
        var second = pay(orderId, "k2", card(APPROVED));
        assertThat(second.getStatusCode().value()).isEqualTo(409);
        assertThat(second.getBody().get("type").asText()).endsWith("/payment-in-progress");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void missingOrInvalidKeyRejected() {
        UUID orderId = order(4590, 1);
        assertThat(pay(orderId, null, card(APPROVED)).getStatusCode().value()).isEqualTo(400);
        assertThat(pay(orderId, "x".repeat(101), card(APPROVED)).getStatusCode().value()).isEqualTo(400);
        assertThat(VINTEM.createdPayments()).isZero();
    }

    @Test
    void invalidBodiesRejected() {
        UUID orderId = order(4590, 1);
        assertThat(pay(orderId, "k1", java.util.Map.of("method", "CARD")).getStatusCode().value()).isEqualTo(422);
        assertThat(pay(orderId, "k2", java.util.Map.of("method", "BOLETO")).getStatusCode().value()).isEqualTo(422);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("AWAITING_PAYMENT");
    }

    @Test
    void cardRejectedByVintemFreesTheOrder() {
        UUID orderId = order(4590, 1);
        var rejected = pay(orderId, "k1", card("4111"));
        assertThat(rejected.getStatusCode().value()).isEqualTo(422);
        assertThat(rejected.getBody().get("type").asText()).endsWith("/payment-rejected");
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("AWAITING_PAYMENT");
        assertThat(pay(orderId, "k2", card(APPROVED)).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void paymentOnConfirmedOrderRejected() {
        UUID orderId = order(4590, 1);
        pay(orderId, "k1", card(APPROVED));
        var again = pay(orderId, "k2", card(APPROVED));
        assertThat(again.getStatusCode().value()).isEqualTo(409);
        assertThat(again.getBody().get("type").asText()).endsWith("/order-confirmed");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void unknownOrderGives404() {
        assertThat(pay(UUID.randomUUID(), "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void vintemDownGives503ThenSameKeySucceeds() {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        var down = pay(orderId, "k1", card(APPROVED));
        assertThat(down.getStatusCode().value()).isEqualTo(503);
        assertThat(down.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(down.getBody().get("type").asText()).endsWith("/payment-unavailable");
        JsonNode order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("PAYMENT_PENDING");
        assertThat(reservation(orderId)).isEqualTo("RESERVED");

        VINTEM.down(false);
        var retried = pay(orderId, "k1", card(APPROVED));
        assertThat(retried.getStatusCode().value()).isEqualTo(200);
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }
}
