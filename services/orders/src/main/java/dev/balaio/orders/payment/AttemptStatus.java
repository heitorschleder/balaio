package dev.balaio.orders.payment;

/**
 * SUBMITTED: sent to vintem, outcome not known yet. AUTHORIZED: card authorized, capture pending.
 * PIX_PENDING: charge created, waiting for the payer. The rest are final, except that a SUCCEEDED
 * attempt on a cancelled order still gets refunded.
 */
public enum AttemptStatus {
    SUBMITTED,
    AUTHORIZED,
    PIX_PENDING,
    SUCCEEDED,
    DECLINED,
    FAILED,
    VOIDED,
    EXPIRED,
    REFUNDED
}
