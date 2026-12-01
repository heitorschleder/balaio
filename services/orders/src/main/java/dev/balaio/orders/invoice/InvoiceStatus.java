package dev.balaio.orders.invoice;

/**
 * AUTHORIZED and REJECTED are Talão's answers (a rejected invoice is numbered too). FAILED: Talão refused
 * the request itself (a 4xx), which no retry can fix. SKIPPED: the orders service did not ask Talão.
 */
public enum InvoiceStatus { AUTHORIZED, REJECTED, FAILED, SKIPPED }
