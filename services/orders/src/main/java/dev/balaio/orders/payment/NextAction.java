package dev.balaio.orders.payment;

/** What the saga still has to ask vintem for after recording a payment's state. */
public enum NextAction {
    NONE,
    CAPTURE,
    VOID,
    REFUND
}
