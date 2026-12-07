package dev.balaio.orders.order;

/**
 * AWAITING_PAYMENT: stock reserved, no payment running. PAYMENT_PENDING: a payment attempt is in
 * flight (card being authorized or captured, Pix charge waiting for the payer). CONFIRMED: paid, stock
 * sold. CANCELLED: expired or cancelled by the buyer, stock released. REFUNDED: confirmed, then its payment
 * was refunded in full in Vintém (ADR 0017); a partial refund leaves the order CONFIRMED.
 */
public enum OrderStatus {
    AWAITING_PAYMENT,
    PAYMENT_PENDING,
    CONFIRMED,
    CANCELLED,
    REFUNDED
}
