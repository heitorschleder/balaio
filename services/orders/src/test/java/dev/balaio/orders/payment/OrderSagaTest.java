package dev.balaio.orders.payment;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import dev.vintem.sdk.model.CardSummary;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.model.PaymentMethod;
import dev.vintem.sdk.model.PaymentStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class OrderSagaTest extends IntegrationTestBase {

    @Autowired
    OrderSaga saga;

    @Autowired
    AttemptRepository attempts;

    @Autowired
    OrderRepository orders;

    private UUID productId;
    private UUID orderId;
    private UUID attemptId;
    private final UUID paymentId = UUID.randomUUID();

    @BeforeEach
    void orderWithCardAttempt() {
        var coffee = CATALOG.add("Café 500 g", 4590);
        productId = coffee.id();
        stock(productId, 5);
        UUID cart = newCart(api());
        setItem(api(), cart, productId, 2);
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(buyer()).retrieve().body(JsonNode.class);
        orderId = UUID.fromString(order.get("id").asText());
        attemptId = UUID.randomUUID();
        attempts.insert(attemptId, orderId, "key-1", PaymentMethod.CARD, 9180, null);
        orders.startAttempt(orderId, attemptId);
    }

    private Payment card(PaymentStatus status, long captured, String declineReason) {
        Instant now = Instant.now();
        return new Payment(paymentId, PaymentMethod.CARD, status, UUID.randomUUID(), 9180, "BRL", captured, 0,
                "Balaio order", declineReason, null, new CardSummary("1111"), null, now, now);
    }

    private String reservationStatus() {
        return jdbc.sql("SELECT status FROM reservation WHERE order_id = :o").param("o", orderId).query(String.class).single();
    }

    @Test
    void declineReturnsOrderToAwaitingPayment() {
        assertThat(saga.apply(attemptId, card(PaymentStatus.DECLINED, 0, "do_not_honor"))).isEqualTo(NextAction.NONE);
        var order = orders.find(orderId).orElseThrow();
        assertThat(order.status()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
        assertThat(order.declineReason()).isEqualTo("do_not_honor");
        var attempt = attempts.find(attemptId).orElseThrow();
        assertThat(attempt.status()).isEqualTo(AttemptStatus.DECLINED);
        assertThat(attempt.vintemPaymentId()).isEqualTo(paymentId);
        assertThat(attempt.nextCheckAt()).isNull();
        assertThat(reservationStatus()).isEqualTo("RESERVED");
    }

    @Test
    void authorizedAsksForCapture() {
        assertThat(saga.apply(attemptId, card(PaymentStatus.AUTHORIZED, 0, null))).isEqualTo(NextAction.CAPTURE);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.AUTHORIZED);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.PAYMENT_PENDING);
    }

    @Test
    void captureConfirmsAndCommitsStock() {
        saga.apply(attemptId, card(PaymentStatus.AUTHORIZED, 0, null));
        assertThat(saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null))).isEqualTo(NextAction.NONE);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.SUCCEEDED);
        assertThat(reservationStatus()).isEqualTo("COMMITTED");
        assertThat(available(productId)).isEqualTo(3);
    }

    @Test
    void applyingTwiceIsNoop() {
        saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null));
        assertThat(saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null))).isEqualTo(NextAction.NONE);
        // An older observation arriving late does not move the attempt back.
        assertThat(saga.apply(attemptId, card(PaymentStatus.AUTHORIZED, 0, null))).isEqualTo(NextAction.NONE);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.SUCCEEDED);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cancelReleasesStock() {
        saga.apply(attemptId, card(PaymentStatus.DECLINED, 0, "do_not_honor"));
        saga.cancel(orderId, CancelReason.BUYER_CANCELLED);
        var order = orders.find(orderId).orElseThrow();
        assertThat(order.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.cancelReason()).isEqualTo("BUYER_CANCELLED");
        assertThat(reservationStatus()).isEqualTo("RELEASED");
        assertThat(available(productId)).isEqualTo(5);
        saga.cancel(orderId, CancelReason.BUYER_CANCELLED); // again: nothing more is released
        assertThat(available(productId)).isEqualTo(5);
    }

    @Test
    void buyerCannotCancelWhileCardIsAuthorizing() {
        assertThatThrownBy(() -> saga.cancel(orderId, CancelReason.BUYER_CANCELLED))
                .isInstanceOf(OrdersException.class).hasMessageContaining("being processed");
        assertThat(available(productId)).isEqualTo(3);
    }

    @Test
    void authorizedOnCancelledOrderAsksForVoid() {
        saga.cancel(orderId, CancelReason.EXPIRED);
        assertThat(saga.apply(attemptId, card(PaymentStatus.AUTHORIZED, 0, null))).isEqualTo(NextAction.VOID);
        assertThat(saga.apply(attemptId, card(PaymentStatus.VOIDED, 0, null))).isEqualTo(NextAction.NONE);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.VOIDED);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void paidOnCancelledOrderAsksForRefund() {
        saga.cancel(orderId, CancelReason.EXPIRED);
        assertThat(saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null))).isEqualTo(NextAction.REFUND);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(reservationStatus()).isEqualTo("RELEASED");
        assertThat(saga.apply(attemptId, card(PaymentStatus.REFUNDED, 9180, null))).isEqualTo(NextAction.NONE);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.REFUNDED);
    }

    @Test
    void authorizationLandingOnFailedAttemptIsVoided() {
        // The reconciler gave up on the attempt while vintem was still processing the authorization.
        saga.cancel(orderId, CancelReason.EXPIRED);
        saga.fail(attemptId, "no_response");
        assertThat(saga.apply(attemptId, card(PaymentStatus.AUTHORIZED, 0, null))).isEqualTo(NextAction.VOID);
        assertThat(saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null))).isEqualTo(NextAction.REFUND);
        assertThat(saga.apply(attemptId, card(PaymentStatus.VOIDED, 0, null))).isEqualTo(NextAction.NONE);
        assertThat(attempts.find(attemptId).orElseThrow().vintemPaymentId()).isEqualTo(paymentId);
    }

    @Test
    void cannotCancelConfirmedOrder() {
        saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null));
        assertThatThrownBy(() -> saga.cancel(orderId, CancelReason.BUYER_CANCELLED))
                .isInstanceOf(OrdersException.class).hasMessageContaining("already paid");
    }

    private Payment refunded(long refunded) {
        Instant now = Instant.now();
        return new Payment(paymentId, PaymentMethod.CARD, refunded >= 9180 ? PaymentStatus.REFUNDED
                : PaymentStatus.PARTIALLY_REFUNDED, UUID.randomUUID(), 9180, "BRL", 9180, refunded, "Balaio order", null,
                null, new CardSummary("1111"), null, now, now);
    }

    @Test
    void cannotCancelRefundedOrder() {
        saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null));
        saga.apply(attemptId, refunded(9180));
        assertThatThrownBy(() -> saga.cancel(orderId, CancelReason.BUYER_CANCELLED))
                .isInstanceOf(OrdersException.class).hasMessageContaining("refunded");
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.REFUNDED);
    }

    @Test
    void partialRefundKeepsTheSaleAndTheStock() {
        saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null));
        assertThat(saga.apply(attemptId, refunded(1000))).isEqualTo(NextAction.NONE);
        assertThat(attempts.find(attemptId).orElseThrow().status()).isEqualTo(AttemptStatus.SUCCEEDED);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(reservationStatus()).isEqualTo("COMMITTED");
    }

    @Test
    void anotherPaymentLandingOnARefundedOrderIsRefunded() {
        saga.apply(attemptId, card(PaymentStatus.CAPTURED, 9180, null));
        saga.apply(attemptId, refunded(9180));
        UUID late = UUID.randomUUID();
        attempts.insert(late, orderId, "key-2", PaymentMethod.CARD, 9180, null);
        Instant now = Instant.now();
        var lateCapture = new Payment(UUID.randomUUID(), PaymentMethod.CARD, PaymentStatus.CAPTURED, UUID.randomUUID(),
                9180, "BRL", 9180, 0, "Balaio order", null, null, new CardSummary("1111"), null, now, now);
        assertThat(saga.apply(late, lateCapture)).isEqualTo(NextAction.REFUND);
        assertThat(orders.find(orderId).orElseThrow().status()).isEqualTo(OrderStatus.REFUNDED);
    }
}
