package dev.balaio.orders.invoice;

/**
 * AUTHORIZED and REJECTED are Talão's answers (a rejected invoice is numbered too). FAILED: Talão refused
 * the request itself (a 4xx problem), which no retry can fix, or returned the invoice in another status
 * (cancelled in Talão before a replay). SKIPPED: the orders service did not ask Talão. After a full refund
 * (ADR 0017) an AUTHORIZED invoice becomes CANCELLED in Talão, or RETURN_REQUIRED when Talão no longer cancels it
 * (past its 24-hour window): the seller then owes a return invoice, which Balaio does not issue.
 */
public enum InvoiceStatus { AUTHORIZED, REJECTED, FAILED, SKIPPED, CANCELLED, RETURN_REQUIRED }
