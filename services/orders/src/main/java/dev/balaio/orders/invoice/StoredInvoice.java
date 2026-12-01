package dev.balaio.orders.invoice;

import java.util.UUID;

/**
 * The invoice of one seller's package of an order. Talão's fields are null for SKIPPED and for FAILED, except a
 * FAILED invoice Talão returned as cancelled; {@code reason} explains REJECTED ({@code "<code>: <reason>"}),
 * FAILED (Talão's detail, or {@code "Talão returned the invoice as <status>"}) and SKIPPED
 * ({@code NO_TAX_ID}, {@code SELLER_NOT_SET_UP} or {@code NO_NCM}).
 */
public record StoredInvoice(UUID orderId, UUID sellerId, InvoiceStatus status, UUID talaoInvoiceId, Integer series,
        Long number, String accessKey, String reason) {}
