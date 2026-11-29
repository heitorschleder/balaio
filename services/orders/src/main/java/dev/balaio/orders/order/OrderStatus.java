package dev.balaio.orders.order;

/**
 * AWAITING_PAYMENT: stock reserved, no payment running. PAYMENT_PENDING: a payment attempt is in
 * flight (card being authorized or captured, Pix charge waiting for the payer). CONFIRMED: paid, stock
 * sold. CANCELLED: expired or cancelled by the buyer, stock released.
 */
public enum OrderStatus {
    AWAITING_PAYMENT,
    PAYMENT_PENDING,
    CONFIRMED,
    CANCELLED
}
