package dev.balaio.orders.invoice;

import dev.balaio.orders.order.Order;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Cancels the invoices of a refunded order in Talão (ADR 0017). Talão cancels an invoice for 24 hours after
 * authorizing it; past that, or when it refuses for any other reason, the invoice is recorded as RETURN_REQUIRED
 * with Talão's explanation: the seller owes a return invoice (nota de devolução), which Balaio does not issue.
 * Only AUTHORIZED rows are touched, so a redelivered event calls Talão for nothing that was already settled.
 */
@Component
@ConditionalOnInvoicing
class InvoiceCanceller {

    /** Sent to Talão as the cancellation reason (15 to 255 characters). */
    static final String REASON = "Order refunded to the buyer";
    private static final String NOT_CANCELLABLE = "invoice-not-cancellable";

    private static final Logger log = LoggerFactory.getLogger(InvoiceCanceller.class);

    private final OrderRepository orders;
    private final InvoiceRepository invoices;
    private final TalaoClient talao;

    InvoiceCanceller(OrderRepository orders, InvoiceRepository invoices, TalaoClient talao) {
        this.orders = orders;
        this.invoices = invoices;
        this.talao = talao;
    }

    /**
     * @throws TalaoUnavailableException when Talão cannot be reached; invoices already settled keep their status
     *         and a later run picks up the rest
     */
    void cancelFor(UUID orderId) {
        Order order = orders.find(orderId).orElse(null);
        if (order == null || order.status() != OrderStatus.REFUNDED) {
            log.warn("order {} is not a refunded order here; its invoices stay", orderId);
            return;
        }
        for (StoredInvoice invoice : invoices.forOrder(orderId)) {
            if (invoice.status() != InvoiceStatus.AUTHORIZED) {
                continue;
            }
            InvoiceStatus result;
            String reason = null;
            try {
                talao.cancel(invoice.talaoInvoiceId(), REASON);
                result = InvoiceStatus.CANCELLED;
            } catch (TalaoRefusedException e) {
                if (NOT_CANCELLABLE.equals(e.slug())
                        && "CANCELLED".equals(talao.get(invoice.talaoInvoiceId()).status())) {
                    result = InvoiceStatus.CANCELLED; // cancelled in Talão already, by us before a crash or by hand
                } else {
                    result = InvoiceStatus.RETURN_REQUIRED;
                    reason = e.detail();
                }
            }
            invoices.settleCancellation(orderId, invoice.sellerId(), result, reason);
            log.info("order {} seller {}: invoice {} {}", orderId, invoice.sellerId(), result, reason == null ? "" : reason);
        }
    }
}
