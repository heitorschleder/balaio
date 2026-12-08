package dev.balaio.orders.order;

import java.time.Instant;
import java.util.UUID;

public record Order(
        UUID id,
        UUID cartId,
        OrderStatus status,
        String buyerName,
        String buyerEmail,
        /** 11 digits, or null when the buyer gave no CPF. */
        String buyerTaxId,
        long totalMinor,
        String currency,
        UUID currentAttemptId,
        String declineReason,
        String cancelReason,
        Instant expiresAt,
        Instant createdAt,
        /** What Vintém has refunded of the payment so far, in centavos; 0 when nothing. */
        long refundedMinor) {}
