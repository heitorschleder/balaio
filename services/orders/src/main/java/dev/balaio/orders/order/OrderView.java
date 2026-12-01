package dev.balaio.orders.order;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An order as the buyer sees it. Amounts in centavos. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderView(
        UUID id,
        OrderStatus status,
        Buyer buyer,
        ShippingAddress shippingAddress,
        List<Line> lines,
        long totalMinor,
        String currency,
        Instant expiresAt,
        String declineReason,
        String cancelReason,
        Payment payment,
        /** One per seller package; only for a confirmed order while invoicing is on (ADR 0016). */
        List<Invoice> invoices,
        Instant createdAt) {

    public record Buyer(String name, String email) {}

    public record Line(UUID productId, String sku, String title, String sellerName, long unitPriceMinor, int quantity,
            long lineTotalMinor) {}

    /** The latest payment attempt. {@code pix} only for a Pix charge waiting for the payer. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Payment(UUID id, String method, String status, String declineReason, Pix pix) {}

    public record Pix(String copyPaste, Instant expiresAt) {}

    /**
     * A seller's invoice for this order. {@code status} is {@code PENDING} (not issued yet) or one of
     * {@code AUTHORIZED}, {@code REJECTED}, {@code FAILED}, {@code SKIPPED}. Series, number and access key exist once
     * Talão numbered it (AUTHORIZED, REJECTED); {@code reason} explains REJECTED, FAILED and SKIPPED.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Invoice(UUID sellerId, String sellerName, String status, Integer series, Long number,
            String accessKey, String reason) {}
}
