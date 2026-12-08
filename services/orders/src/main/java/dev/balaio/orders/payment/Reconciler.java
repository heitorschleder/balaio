package dev.balaio.orders.payment;

import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import dev.vintem.sdk.RequestOptions;
import dev.vintem.sdk.VintemApiException;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.model.PaymentMethod;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Finishes what payment requests left half-done, and is the only thing that moves an order once the
 * buyer stops asking (ADR 0005): expires unpaid orders, captures, voids and refunds, polls Pix charges,
 * and finds payments whose create response was lost.
 */
@Component
public class Reconciler {

    private static final Logger log = LoggerFactory.getLogger(Reconciler.class);

    static final int BATCH = 20;
    /** While an attempt is being worked on, other passes and instances leave it alone. */
    static final Duration LEASE = Duration.ofSeconds(60);
    /** A card request with no trace in vintem after this long never got there. */
    static final Duration ABANDON_AFTER = Duration.ofMinutes(2);
    /** How far back from the attempt the payment list is searched, for clock differences. */
    static final Duration LIST_SLACK = Duration.ofSeconds(60);
    static final int MAX_BACKOFF_SECONDS = 300;
    /** Reason recorded on a card attempt that never reached vintem; the buyer may retry its key. */
    static final String NO_RESPONSE = "no_response";

    private final AttemptRepository attempts;
    private final OrderRepository orders;
    private final OrderSaga saga;
    private final PaymentService payments;
    private final Clock clock;

    public Reconciler(AttemptRepository attempts, OrderRepository orders, OrderSaga saga, PaymentService payments,
            Clock clock) {
        this.attempts = attempts;
        this.orders = orders;
        this.saga = saga;
        this.payments = payments;
        this.clock = clock;
    }

    /** One pass; returns how many orders and attempts it looked at. */
    public int runOnce() {
        int handled = 0;
        // One order or attempt that fails (a deadlock, a bug, bad data) is logged and skipped; it must not
        // stop the pass for the others.
        for (UUID orderId : orders.expired(BATCH)) {
            try {
                saga.cancel(orderId, CancelReason.EXPIRED);
                handled++; // a failure is not counted, so a stuck order cannot keep the job looping
            } catch (RuntimeException e) {
                log.error("expired order {} could not be cancelled, next pass retries it", orderId, e);
            }
        }
        // Confirmed orders whose payment may have been refunded in Vintém without a webhook reaching Balaio.
        // A failure keeps the lease, so the order is read again after LEASE.
        for (UUID attemptId : orders.claimRefundChecks(BATCH, LEASE)) {
            try {
                payments.refreshAndAct(attemptId);
            } catch (RuntimeException e) {
                log.warn("refund check of attempt {} failed, next try in {} s: {}", attemptId, LEASE.toSeconds(), e.toString());
            }
            handled++;
        }
        for (PaymentAttempt attempt : attempts.claimDue(BATCH, LEASE)) {
            long backoff = Math.min(1L << Math.min(attempt.checks(), 16), MAX_BACKOFF_SECONDS);
            try {
                reconcile(attempt);
            } catch (PaymentService.Unavailable | VintemApiException e) {
                log.warn("attempt {} could not be reconciled, next try in {} s: {}", attempt.id(), backoff, e.getMessage());
                attempts.recordError(attempt.id(), e.getMessage(), Duration.ofSeconds(backoff));
            } catch (RuntimeException e) {
                log.error("attempt {} failed to reconcile, next try in {} s", attempt.id(), backoff, e);
                attempts.recordError(attempt.id(), e.toString(), Duration.ofSeconds(backoff));
            }
            handled++;
        }
        return handled;
    }

    private void reconcile(PaymentAttempt attempt) {
        if (attempt.vintemPaymentId() != null) {
            payments.refreshAndAct(attempt.id());
            return;
        }
        if (attempt.status() != AttemptStatus.SUBMITTED) {
            attempts.update(attempt.id(), null, attempt.status(), attempt.declineReason(), null, null, null);
            return;
        }
        boolean orderCancelled = orders.find(attempt.orderId()).orElseThrow().status() == OrderStatus.CANCELLED;
        if (attempt.method() == PaymentMethod.PIX && !orderCancelled) {
            // No card data involved: the charge can be created again with the same key and body. Never for a
            // cancelled order, though: that would put a live charge on it. Its charge is only looked up below.
            Payment charge = payments.call(client -> client.payments()
                    .createPix(PaymentService.pixBody(attempt), RequestOptions.idempotencyKey(attempt.vintemKey()))
                    .value());
            payments.runNextAction(attempt.id(), saga.apply(attempt.id(), charge), charge);
            return;
        }
        Optional<Payment> found = findByDescription(attempt);
        if (found.isPresent()) {
            payments.runNextAction(attempt.id(), saga.apply(attempt.id(), found.get()), found.get());
            return;
        }
        // Never give up on a request that may still be on its way to vintem.
        Instant now = clock.instant();
        boolean pastGrace = attempt.createdAt().isBefore(now.minus(AttemptRepository.REQUEST_GRACE));
        if ((orderCancelled && pastGrace) || attempt.createdAt().isBefore(now.minus(ABANDON_AFTER))) {
            saga.fail(attempt.id(), NO_RESPONSE, attempt.updatedAt()); // a resend since the claim wins
        }
    }

    /** Vintem's list is newest first; stop once it reaches payments older than the attempt. */
    private Optional<Payment> findByDescription(PaymentAttempt attempt) {
        Instant since = attempt.createdAt().minus(LIST_SLACK);
        String description = attempt.description();
        return payments.call(client -> client.payments().listAll(100)
                .takeWhile(p -> p.createdAt() == null || !p.createdAt().isBefore(since))
                .filter(p -> description.equals(p.description()))
                .findFirst());
    }
}
