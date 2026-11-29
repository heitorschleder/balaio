package dev.balaio.orders.payment;

import dev.vintem.sdk.model.PaymentMethod;
import java.time.Instant;
import java.util.UUID;

/** One shopper request to pay an order, identified by the shopper's Idempotency-Key. */
public record PaymentAttempt(
        UUID id,
        UUID orderId,
        String clientKey,
        PaymentMethod method,
        long amountMinor,
        Integer pixExpiresIn,
        UUID vintemPaymentId,
        AttemptStatus status,
        String declineReason,
        String pixCopyPaste,
        Instant pixExpiresAt,
        int checks,
        Instant nextCheckAt,
        String lastError,
        Instant createdAt,
        Instant updatedAt) {

    /** The Idempotency-Key for vintem: one per attempt, so a retry of the attempt cannot charge twice. */
    public String vintemKey() {
        return "balaio:" + id;
    }

    public String vintemKey(String operation) {
        return vintemKey() + ":" + operation;
    }

    /** Lets the reconciler find the payment in vintem's list when the create response was lost. */
    public String description() {
        return "Balaio order " + orderId + " payment " + id;
    }
}
