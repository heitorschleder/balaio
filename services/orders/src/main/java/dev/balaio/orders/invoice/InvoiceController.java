package dev.balaio.orders.invoice;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.OrderRepository;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The XML of an order's invoice, fetched from Talão. Like {@code GET /orders/{id}}, the order id is the
 * capability; only an invoice Talão issued for that order and seller is served.
 */
@RestController
@ConditionalOnInvoicing
class InvoiceController {

    private final OrderRepository orders;
    private final InvoiceRepository invoices;
    private final TalaoClient talao;

    InvoiceController(OrderRepository orders, InvoiceRepository invoices, TalaoClient talao) {
        this.orders = orders;
        this.invoices = invoices;
        this.talao = talao;
    }

    @GetMapping("/orders/{id}/invoices/{sellerId}/xml")
    ResponseEntity<byte[]> xml(@PathVariable UUID id, @PathVariable UUID sellerId) {
        if (orders.find(id).isEmpty()) {
            throw OrdersException.notFound("order " + id + " does not exist");
        }
        UUID talaoInvoiceId = invoices.find(id, sellerId).map(StoredInvoice::talaoInvoiceId)
                .orElseThrow(() -> OrdersException.invoiceNotFound(id, sellerId));
        try {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(talao.xml(talaoInvoiceId));
        } catch (TalaoUnavailableException e) {
            throw OrdersException.talaoUnavailable();
        } catch (TalaoRefusedException e) {
            // Talão no longer has it (its database was reset): nothing to serve.
            throw OrdersException.invoiceNotFound(id, sellerId);
        }
    }
}
