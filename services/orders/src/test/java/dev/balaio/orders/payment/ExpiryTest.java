package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.vintem.sdk.model.PaymentStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ExpiryTest extends IntegrationTestBase {

    @Autowired
    Reconciler reconciler;

    @Autowired
    OrderSaga saga;

    @Autowired
    PaymentService payments;

    @Autowired
    AttemptRepository attempts;

    private String reservation(UUID orderId) {
        return jdbc.sql("SELECT status FROM reservation WHERE order_id = :o").param("o", orderId).query(String.class).single();
    }

    @Test
    void unpaidOrderExpiresAndReleasesStock() {
        UUID orderId = order(4590, 2);
        expire(orderId);
        reconciler.runOnce();

        JsonNode order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(order.get("cancelReason").asText()).isEqualTo("EXPIRED");
        assertThat(order.has("expiresAt")).isFalse();
        assertThat(reservation(orderId)).isEqualTo("RELEASED");

        var late = pay(orderId, "k1", card("4111111111111111"));
        assertThat(late.getStatusCode().value()).isEqualTo(409);
        assertThat(late.getBody().get("type").asText()).endsWith("/order-expired");
    }

    @Test
    void payingAfterDeadlineBeforeReconcilerRejected() {
        UUID orderId = order(4590, 1);
        expire(orderId);
        var late = pay(orderId, "k1", card("4111111111111111"));
        assertThat(late.getStatusCode().value()).isEqualTo(409);
        assertThat(late.getBody().get("type").asText()).endsWith("/order-expired");
        assertThat(VINTEM.createdPayments()).isZero();
    }

    @Test
    void retryOfVoidedPaymentDoesNotSayPaid() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        pay(orderId, "k1", card("4111111111111111"));
        expire(orderId);
        reconciler.runOnce();

        var retried = pay(orderId, "k1", card("4111111111111111"));
        assertThat(retried.getStatusCode().value()).isEqualTo(409);
        assertThat(retried.getBody().get("type").asText()).endsWith("/order-expired");
    }

    @Test
    void authorizedAttemptOnExpiredOrderIsVoided() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        pay(orderId, "k1", card("4111111111111111"));
        expire(orderId);

        reconciler.runOnce();

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(VINTEM.voids()).isEqualTo(1);
        assertThat(VINTEM.all().getFirst().status()).isEqualTo(PaymentStatus.VOIDED);
        assertThat(attemptStatus(orderId)).isEqualTo("VOIDED");
        assertThat(reservation(orderId)).isEqualTo("RELEASED");
    }

    @Test
    void captureAfterExpiryIsRefundedAtOnce() {
        UUID orderId = order(4590, 1);
        VINTEM.failCaptures(true);
        assertThat(pay(orderId, "k1", card("4111111111111111")).getStatusCode().value()).isEqualTo(202);
        UUID attemptId = attempts.forOrder(orderId).getFirst().id();
        // The order expires while the request's capture is on its way to vintem.
        expire(orderId);
        saga.cancel(orderId, CancelReason.EXPIRED);
        VINTEM.failCaptures(false);

        payments.runNextAction(attemptId, NextAction.CAPTURE, VINTEM.all().getFirst());

        assertThat(VINTEM.captures()).isEqualTo(1);
        assertThat(VINTEM.refunds()).containsExactly(VINTEM.all().getFirst().id() + ":4590");
        assertThat(attemptStatus(orderId)).isEqualTo("REFUNDED");
    }
}
