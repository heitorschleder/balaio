package dev.balaio.orders.payment;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.Order;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import dev.balaio.orders.order.OrderViews;
import dev.balaio.orders.order.OrderView;
import dev.vintem.sdk.Idempotent;
import dev.vintem.sdk.RequestOptions;
import dev.vintem.sdk.VintemApiException;
import dev.vintem.sdk.VintemClient;
import dev.vintem.sdk.VintemConnectionException;
import dev.vintem.sdk.model.CardDetails;
import dev.vintem.sdk.model.CreateCardPayment;
import dev.vintem.sdk.model.CreatePixCharge;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.model.PaymentMethod;
import dev.vintem.sdk.model.RefundPayment;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pays orders through vintem. Local state changes are short transactions in {@link OrderSaga}; the
 * calls to vintem happen between them, each with a key derived from the attempt, so repeating any
 * of them (a retried request, the reconciler) returns the first result instead of charging again.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** The response to a payment request: the order and the HTTP status that describes the attempt. */
    public record PayResult(OrderView order, int httpStatus) {}

    /** Vintem could not be asked, or did not answer; the operation may or may not have happened. */
    static final class Unavailable extends RuntimeException {
        Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final OrderRepository orders;
    private final AttemptRepository attempts;
    private final OrderSaga saga;
    private final OrderViews views;
    private final ObjectProvider<VintemClient> vintem;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentService(OrderRepository orders, AttemptRepository attempts, OrderSaga saga, OrderViews views,
            ObjectProvider<VintemClient> vintem, TransactionTemplate tx, Clock clock) {
        this.orders = orders;
        this.attempts = attempts;
        this.saga = saga;
        this.views = views;
        this.vintem = vintem;
        this.tx = tx;
        this.clock = clock;
    }

    public PayResult pay(UUID orderId, String clientKey, PaymentRequest request) {
        PaymentMethod method = PaymentMethod.valueOf(request.method());
        PaymentAttempt attempt = tx.execute(status -> startOrResume(orderId, clientKey, method));
        if (attempt.status() == AttemptStatus.FAILED) {
            // Nothing was charged under this key, and it must stay that way: a late resend could
            // create a payment no attempt is waiting for.
            return respond(attempt);
        }

        // A known key is sent to vintem again too: vintem replays its first answer, or answers 409 when the
        // card differs, which is how a reused key with another card is caught without storing card data.
        Idempotent<Payment> created;
        try {
            created = create(attempt, request);
        } catch (Unavailable e) {
            if (attempt.status() != AttemptStatus.SUBMITTED) {
                return respond(attempt); // the outcome is already known here
            }
            attempts.recordError(attempt.id(), e.getMessage(), AttemptRepository.REQUEST_GRACE);
            throw OrdersException.paymentUnavailable();
        } catch (VintemApiException e) {
            throw rejected(attempt, e);
        }
        if (created.replayed()) {
            // A replay shows the payment as it was when first created; act on its state now.
            saga.apply(attempt.id(), created.value());
            try {
                refreshAndAct(attempt.id());
            } catch (Unavailable e) {
                attempts.recordError(attempt.id(), e.getMessage(), AttemptRepository.REQUEST_GRACE);
            }
        } else {
            runNextAction(attempt.id(), saga.apply(attempt.id(), created.value()), created.value());
        }
        return respond(attempts.find(attempt.id()).orElseThrow());
    }

    /**
     * Finds the attempt for this key or starts a new one. A known key is resumed as it is; a new key
     * is accepted only when the order is waiting for a payment.
     */
    private PaymentAttempt startOrResume(UUID orderId, String clientKey, PaymentMethod method) {
        Order order = orders.lock(orderId).orElseThrow(() -> OrdersException.notFound("order " + orderId + " does not exist"));
        var existing = attempts.findByKey(orderId, clientKey);
        if (existing.isPresent()) {
            PaymentAttempt attempt = existing.get();
            if (attempt.method() != method) {
                throw OrdersException.idempotencyConflict(
                        "Idempotency-Key " + clientKey + " was used for a " + attempt.method() + " payment of this order");
            }
            if (attempt.status() == AttemptStatus.SUBMITTED && order.status() == OrderStatus.CANCELLED) {
                throw cancelled(order);
            }
            return attempt;
        }
        switch (order.status()) {
            case PAYMENT_PENDING -> throw OrdersException.paymentInProgress();
            case CONFIRMED -> throw OrdersException.orderConfirmed(orderId);
            case CANCELLED -> throw cancelled(order);
            case AWAITING_PAYMENT -> { }
        }
        Instant now = clock.instant();
        if (!order.expiresAt().isAfter(now)) {
            throw OrdersException.orderExpired(orderId);
        }
        Integer pixExpiresIn = null;
        if (method == PaymentMethod.PIX) {
            // The charge lives as long as the reservation; vintem accepts 60 s to 24 h.
            long seconds = Duration.between(now, order.expiresAt()).toSeconds();
            pixExpiresIn = (int) Math.max(60, Math.min(86_400, seconds));
        }
        UUID attemptId = UUID.randomUUID();
        attempts.insert(attemptId, orderId, clientKey, method, order.totalMinor(), pixExpiresIn);
        orders.startAttempt(orderId, attemptId);
        return attempts.find(attemptId).orElseThrow();
    }

    private static OrdersException cancelled(Order order) {
        return "EXPIRED".equals(order.cancelReason())
                ? OrdersException.orderExpired(order.id())
                : OrdersException.orderCancelled(order.id());
    }

    private Idempotent<Payment> create(PaymentAttempt attempt, PaymentRequest request) {
        var options = RequestOptions.idempotencyKey(attempt.vintemKey());
        return call(client -> {
            if (attempt.method() == PaymentMethod.PIX) {
                return client.payments().createPix(pixBody(attempt), options);
            }
            var card = request.card();
            return client.payments().createCard(new CreateCardPayment(attempt.amountMinor(), "BRL", attempt.description(),
                    new CardDetails(card.number(), card.expMonth(), card.expYear(), card.cvc(), card.holderName())),
                    options);
        });
    }

    /** The Pix body is rebuilt from the attempt alone, so the reconciler can resend it byte for byte. */
    static CreatePixCharge pixBody(PaymentAttempt attempt) {
        return new CreatePixCharge(attempt.amountMinor(), "BRL", attempt.description(), attempt.pixExpiresIn());
    }

    private OrdersException rejected(PaymentAttempt attempt, VintemApiException e) {
        if (e.status() == 409 && e.code().equals("idempotency-conflict")) {
            return OrdersException.idempotencyConflict(
                    "this Idempotency-Key was already used with different payment details; use a new key");
        }
        if (e.status() == 409 && e.code().equals("idempotency-in-progress")) {
            return OrdersException.paymentInProgress();
        }
        if (e.status() == 401 || e.status() == 403 || e.status() == 429 || e.status() >= 500) {
            log.error("vintem refused the payment call for attempt {}: {}", attempt.id(), e.getMessage());
            attempts.recordError(attempt.id(), e.getMessage(), AttemptRepository.REQUEST_GRACE);
            return OrdersException.paymentUnavailable();
        }
        saga.fail(attempt.id(), e.detail());
        return OrdersException.paymentRejected(e.detail());
    }

    /** Reads the payment from vintem, records it and performs what is left (capture, void or refund). */
    void refreshAndAct(UUID attemptId) {
        PaymentAttempt attempt = attempts.find(attemptId).orElseThrow();
        Payment payment = call(client -> client.payments().get(attempt.vintemPaymentId()));
        runNextAction(attemptId, saga.apply(attemptId, payment), payment);
    }

    /**
     * Performs the saga's next step. A failure leaves the attempt scheduled for the reconciler, which
     * repeats the step with the same key.
     */
    void runNextAction(UUID attemptId, NextAction next, Payment payment) {
        PaymentAttempt attempt = attempts.find(attemptId).orElseThrow();
        try {
            Payment result = switch (next) {
                case NONE -> null;
                case CAPTURE -> call(client -> client.payments().capture(payment.id(), null,
                        RequestOptions.idempotencyKey(attempt.vintemKey("capture"))).value());
                case VOID -> call(client -> client.payments().voidPayment(payment.id(),
                        RequestOptions.idempotencyKey(attempt.vintemKey("void"))).value());
                case REFUND -> call(client -> client.payments().refund(payment.id(),
                        new RefundPayment(payment.capturedMinor() - payment.refundedMinor()),
                        RequestOptions.idempotencyKey(attempt.vintemKey("refund"))).value());
            };
            if (result != null) {
                saga.apply(attemptId, result);
            }
        } catch (Unavailable | VintemApiException e) {
            log.warn("{} of attempt {} did not complete, the reconciler will retry: {}", next, attemptId, e.getMessage());
            attempts.recordError(attemptId, next + ": " + e.getMessage(), AttemptRepository.REQUEST_GRACE);
        }
    }

    private PayResult respond(PaymentAttempt attempt) {
        OrderView order = views.get(attempt.orderId());
        return switch (attempt.status()) {
            case DECLINED -> throw OrdersException.paymentDeclined(attempt.declineReason());
            case FAILED -> throw OrdersException.paymentRejected(attempt.declineReason());
            case SUBMITTED, AUTHORIZED, PIX_PENDING -> new PayResult(order, 202);
            case SUCCEEDED, VOIDED, EXPIRED, REFUNDED -> new PayResult(order, 200);
        };
    }

    interface VintemCall<T> {
        T call(VintemClient client);
    }

    /** Runs a vintem call, turning "no answer" into {@link Unavailable}. API errors pass through. */
    <T> T call(VintemCall<T> call) {
        VintemClient client = vintem.getIfAvailable();
        if (client == null) {
            throw new Unavailable("VINTEM_API_KEY is not configured", null);
        }
        try {
            return call.call(client);
        } catch (VintemConnectionException e) {
            throw new Unavailable("vintem did not answer: " + e.getMessage(), e);
        } catch (VintemApiException e) {
            if (e.status() >= 500 || e.status() == 429) {
                throw new Unavailable("vintem answered " + e.status() + " " + e.code(), e);
            }
            throw e;
        }
    }
}
