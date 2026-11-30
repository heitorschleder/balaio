package dev.balaio.orders.payment;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.inventory.StockRepository;
import dev.balaio.orders.order.Order;
import dev.balaio.orders.order.OrderEvents;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.model.PaymentMethod;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The order saga's state machine (ADR 0005). It only records facts and decides; calls to vintem are
 * made by {@link PaymentService} and {@link Reconciler} outside any transaction. Every method locks
 * the order row first, then the attempt row, so concurrent observations of the same payment (the
 * request, the reconciler, a webhook) apply one after the other, and applying one twice changes nothing.
 */
@Component
public class OrderSaga {

    /** How often a Pix charge waiting for its payer is polled when no webhook arrives. */
    static final Duration PIX_POLL = Duration.ofSeconds(5);

    private final OrderRepository orders;
    private final AttemptRepository attempts;
    private final StockRepository stock;
    private final OrderEvents events;
    private final TransactionTemplate tx;

    public OrderSaga(OrderRepository orders, AttemptRepository attempts, StockRepository stock, OrderEvents events,
            TransactionTemplate tx) {
        this.orders = orders;
        this.attempts = attempts;
        this.stock = stock;
        this.events = events;
        this.tx = tx;
    }

    /** Records vintem's view of the attempt's payment and returns what is left to ask vintem for. */
    public NextAction apply(UUID attemptId, Payment payment) {
        UUID orderId = attempts.find(attemptId).orElseThrow().orderId();
        return tx.execute(status -> {
            Order order = orders.lock(orderId).orElseThrow();
            PaymentAttempt attempt = attempts.lock(attemptId);
            AttemptStatus observed = map(payment);
            boolean advances = observed != null && rank(observed) > rank(attempt.status());
            AttemptStatus now = advances ? observed : attempt.status();
            boolean current = attemptId.equals(order.currentAttemptId());
            boolean open = order.status() == OrderStatus.AWAITING_PAYMENT || order.status() == OrderStatus.PAYMENT_PENDING;

            if (advances) {
                switch (now) {
                    case SUCCEEDED -> {
                        if (open) {
                            if (!current) {
                                orders.startAttempt(orderId, attemptId);
                            }
                            orders.setStatus(orderId, OrderStatus.CONFIRMED);
                            stock.commit(orderId);
                            events.confirmed(orderId);
                            order = orders.find(orderId).orElseThrow();
                        }
                    }
                    case DECLINED, VOIDED, EXPIRED -> {
                        if (current && order.status() == OrderStatus.PAYMENT_PENDING) {
                            orders.backToAwaitingPayment(orderId, now == AttemptStatus.DECLINED ? payment.declineReason() : null);
                        }
                    }
                    default -> { }
                }
            }

            NextAction next = nextAction(now, order, attemptId);
            if (attempt.status() == AttemptStatus.FAILED && observed != null) {
                // Given up locally (no answer in time) but vintem did take the payment after all:
                // release the hold or return the money.
                next = switch (observed) {
                    case AUTHORIZED -> NextAction.VOID;
                    case SUCCEEDED -> NextAction.REFUND;
                    default -> next;
                };
            }
            attempts.update(attemptId, payment.id(), now,
                    advances && now == AttemptStatus.DECLINED ? payment.declineReason() : attempt.declineReason(),
                    payment.pix() == null ? null : payment.pix().copyPaste(),
                    payment.pix() == null ? null : payment.pix().expiresAt(),
                    nextCheck(now, next));
            return next;
        });
    }

    /** Marks an attempt that vintem refused outright (a 4xx other than a conflict): nothing was charged. */
    public void fail(UUID attemptId, String reason) {
        fail(attemptId, reason, null);
    }

    /**
     * Marks an attempt failed, unless it changed after {@code readAt} (the buyer resent it in the
     * meantime, so it may be on its way to vintem right now). Null fails it whenever it is still SUBMITTED.
     */
    public void fail(UUID attemptId, String reason, Instant readAt) {
        UUID orderId = attempts.find(attemptId).orElseThrow().orderId();
        tx.executeWithoutResult(status -> {
            Order order = orders.lock(orderId).orElseThrow();
            PaymentAttempt attempt = attempts.lock(attemptId);
            if (attempt.status() != AttemptStatus.SUBMITTED
                    || (readAt != null && attempt.updatedAt().isAfter(readAt))) {
                return;
            }
            attempts.update(attemptId, null, AttemptStatus.FAILED, reason, null, null, null);
            if (attemptId.equals(order.currentAttemptId()) && order.status() == OrderStatus.PAYMENT_PENDING) {
                orders.backToAwaitingPayment(orderId, null);
            }
        });
    }

    /**
     * Cancels an unpaid order and puts its stock back on sale. Payments still in flight are settled
     * by the reconciler: an authorization is voided, a Pix charge paid late is refunded.
     */
    public void cancel(UUID orderId, CancelReason reason) {
        tx.executeWithoutResult(status -> {
            Order order = orders.lock(orderId)
                    .orElseThrow(() -> OrdersException.notFound("order " + orderId + " does not exist"));
            switch (order.status()) {
                case CANCELLED -> {
                    return;
                }
                case CONFIRMED -> throw OrdersException.orderConfirmed(orderId);
                default -> { }
            }
            var inFlight = attempts.forOrder(orderId).stream()
                    .filter(a -> a.method() == PaymentMethod.CARD)
                    .anyMatch(a -> a.status() == AttemptStatus.SUBMITTED || a.status() == AttemptStatus.AUTHORIZED);
            if (reason == CancelReason.BUYER_CANCELLED && inFlight) {
                throw OrdersException.paymentInProgress();
            }
            orders.cancel(orderId, reason.name());
            stock.release(orderId);
            // Settle every payment still open on the next reconciler pass: void an authorization, find out
            // what happened to a request without an answer, keep polling a Pix charge (refunded if paid late).
            for (PaymentAttempt attempt : attempts.forOrder(orderId)) {
                if (attempt.status() == AttemptStatus.AUTHORIZED || attempt.status() == AttemptStatus.SUBMITTED
                        || attempt.status() == AttemptStatus.PIX_PENDING) {
                    attempts.scheduleCheckNow(attempt.id());
                }
            }
        });
    }

    private static NextAction nextAction(AttemptStatus status, Order order, UUID attemptId) {
        boolean paidByAnother = order.status() == OrderStatus.CONFIRMED && !attemptId.equals(order.currentAttemptId());
        return switch (status) {
            case AUTHORIZED -> order.status() == OrderStatus.CANCELLED || paidByAnother ? NextAction.VOID : NextAction.CAPTURE;
            case SUCCEEDED -> order.status() == OrderStatus.CANCELLED || paidByAnother ? NextAction.REFUND : NextAction.NONE;
            default -> NextAction.NONE;
        };
    }

    private static Duration nextCheck(AttemptStatus status, NextAction next) {
        if (next != NextAction.NONE) {
            return AttemptRepository.REQUEST_GRACE; // the caller acts now; the reconciler is the fallback
        }
        return switch (status) {
            case PIX_PENDING -> PIX_POLL;
            case SUBMITTED -> AttemptRepository.KEEP;
            default -> null;
        };
    }

    /** Vintem's payment status as an attempt status; null for a status this version does not know. */
    private static AttemptStatus map(Payment payment) {
        return switch (payment.status()) {
            case DECLINED -> AttemptStatus.DECLINED;
            case AUTHORIZED -> AttemptStatus.AUTHORIZED;
            case PENDING -> AttemptStatus.PIX_PENDING;
            case CAPTURED, PAID -> AttemptStatus.SUCCEEDED;
            case VOIDED -> AttemptStatus.VOIDED;
            case EXPIRED -> AttemptStatus.EXPIRED;
            case PARTIALLY_REFUNDED, REFUNDED -> AttemptStatus.REFUNDED;
            case UNKNOWN -> null;
        };
    }

    /** Attempts only move forward, so a late or repeated observation cannot undo a newer one. */
    private static int rank(AttemptStatus status) {
        return switch (status) {
            case SUBMITTED -> 0;
            case AUTHORIZED, PIX_PENDING -> 1;
            case SUCCEEDED, DECLINED, FAILED, VOIDED, EXPIRED -> 2;
            case REFUNDED -> 3;
        };
    }
}
