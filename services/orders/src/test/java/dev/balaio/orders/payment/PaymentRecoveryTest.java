package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PaymentRecoveryTest extends IntegrationTestBase {

    private static final String APPROVED = "4111111111111111";

    @Autowired
    Reconciler reconciler;

    @Test
    void lostAuthorizeResponseIsFoundByDescription() {
        UUID orderId = order(4590, 1);
        VINTEM.dropResponses(2); // the first try and the SDK's retry both lose their response
        assertThat(pay(orderId, "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(503);
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("PAYMENT_PENDING");

        makeChecksDue();
        reconciler.runOnce();

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.captures()).isEqualTo(1);
    }

    @Test
    void buyerRetryAfterLostResponseChargesOnce() {
        UUID orderId = order(4590, 1);
        VINTEM.dropResponses(2);
        pay(orderId, "k1", card(APPROVED));
        var retried = pay(orderId, "k1", card(APPROVED));
        assertThat(retried.getStatusCode().value()).isEqualTo(200);
        assertThat(retried.getBody().get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.captures()).isEqualTo(1);
    }

    @Test
    void failedCaptureIsRetried() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        var response = pay(orderId, "k1", card(APPROVED));
        assertThat(response.getStatusCode().value()).isEqualTo(202);
        assertThat(response.getBody().get("payment").get("status").asText()).isEqualTo("AUTHORIZED");

        makeChecksDue();
        reconciler.runOnce(); // still failing: stays authorized
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("PAYMENT_PENDING");

        VINTEM.failCaptures(false);
        makeChecksDue();
        reconciler.runOnce();
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.captures()).isEqualTo(1);
    }

    @Test
    void notDueAttemptsAreLeftAlone() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        pay(orderId, "k1", card(APPROVED));
        VINTEM.failCaptures(false);
        reconciler.runOnce(); // the request's grace period has not passed
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    void cardThatNeverReachedVintemFreesTheOrder() {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        pay(orderId, "k1", card(APPROVED));
        VINTEM.down(false);
        jdbc.sql("UPDATE payment_attempt SET created_at = now() - interval '3 minutes' WHERE order_id = :o")
                .param("o", orderId).update();

        makeChecksDue();
        reconciler.runOnce();

        assertThat(attemptStatus(orderId)).isEqualTo("FAILED");
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("AWAITING_PAYMENT");
        // The buyer retrying the same key after the outage still gets the order paid, once.
        var retried = pay(orderId, "k1", card(APPROVED));
        assertThat(retried.getStatusCode().value()).isEqualTo(200);
        assertThat(retried.getBody().get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void requestStillInFlightIsNotAbandonedWhenTheOrderExpires() {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        pay(orderId, "k1", card(APPROVED));
        VINTEM.down(false); // vintem is back, but the request has not landed there yet
        expire(orderId);
        reconciler.runOnce();
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(attemptStatus(orderId)).isEqualTo("SUBMITTED"); // within the request's grace period
    }

    @Test
    void pixWhoseCreateWasLostIsResent() {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(503);
        VINTEM.down(false);

        makeChecksDue();
        reconciler.runOnce();

        var order = getOrder(orderId);
        assertThat(order.get("payment").get("status").asText()).isEqualTo("PIX_PENDING");
        assertThat(order.get("payment").get("pix").get("copyPaste").asText()).isNotEmpty();
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void pixForACancelledOrderIsNotCreatedAgain() {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(503);
        expire(orderId);
        reconciler.runOnce(); // cancels the order; vintem is still down
        VINTEM.down(false);
        jdbc.sql("UPDATE payment_attempt SET created_at = now() - interval '1 minute' WHERE order_id = :o")
                .param("o", orderId).update();

        makeChecksDue();
        reconciler.runOnce();

        assertThat(VINTEM.createdPayments()).isZero();
        assertThat(attemptStatus(orderId)).isEqualTo("FAILED");
        var order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(order.get("payment").has("pix")).isFalse();
    }

    @Test
    void pixThatLandedBeforeTheOrderWasCancelledIsFoundNotCreated() {
        UUID orderId = order(4590, 1);
        VINTEM.dropResponses(2); // the charge is created, both answers are lost
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(503);
        expire(orderId);
        reconciler.runOnce();
        makeChecksDue();
        reconciler.runOnce();

        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(attemptStatus(orderId)).isEqualTo("PIX_PENDING");
        var order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(order.get("payment").has("pix")).isFalse(); // never show a code for a dead order

        VINTEM.payPix(VINTEM.all().getFirst().id()); // paid anyway, by someone who had the code
        makeChecksDue();
        reconciler.runOnce();
        assertThat(VINTEM.refunds()).containsExactly(VINTEM.all().getFirst().id() + ":4590");
    }

    @Test
    void resendDuringAbandonWins() throws Exception {
        UUID orderId = order(4590, 1);
        VINTEM.down(true);
        assertThat(pay(orderId, "k1", card(APPROVED)).getStatusCode().value()).isEqualTo(503);
        VINTEM.down(false);
        jdbc.sql("UPDATE payment_attempt SET created_at = now() - interval '3 minutes' WHERE order_id = :o")
                .param("o", orderId).update();
        makeChecksDue();
        var search = VINTEM.pause("GET", "/payments");
        var create = VINTEM.pause("POST", "/payments/card");

        // The reconciler claims the attempt and searches vintem's list: nothing there yet.
        var pass = CompletableFuture.runAsync(reconciler::runOnce);
        search.awaitArrived();
        // Meanwhile the buyer resends the same key; the create is on its way to vintem.
        var resend = CompletableFuture.supplyAsync(() -> pay(orderId, "k1", card(APPROVED)));
        create.awaitArrived();
        search.release();
        pass.get(10, TimeUnit.SECONDS); // would give the attempt up as never sent
        create.release();

        var response = resend.get(10, TimeUnit.SECONDS);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
        assertThat(VINTEM.voids()).isZero();
    }
}
