package dev.balaio.orders.order;

import dev.balaio.orders.OrdersProperties;
import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.invoice.InvoiceRepository;
import dev.balaio.orders.invoice.StoredInvoice;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Builds {@link OrderView}s from the order, its lines, its current payment attempt and its invoices. */
@Component
public class OrderViews {

    private record AttemptRow(UUID id, String method, String status, String declineReason, String pixCopyPaste,
            Instant pixExpiresAt) {}

    /** The reason the invoicing consumer stores for an order without a CPF. */
    private static final String NO_TAX_ID = "NO_TAX_ID";

    private final OrderRepository orders;
    private final InvoiceRepository invoices;
    private final OrdersProperties properties;
    private final JdbcClient jdbc;

    public OrderViews(OrderRepository orders, InvoiceRepository invoices, OrdersProperties properties, JdbcClient jdbc) {
        this.orders = orders;
        this.invoices = invoices;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    public OrderView get(UUID orderId) {
        Order order = orders.find(orderId)
                .orElseThrow(() -> OrdersException.notFound("order " + orderId + " does not exist"));
        List<OrderRepository.Line> orderLines = orders.lines(orderId);
        var lines = orderLines.stream()
                .map(l -> new OrderView.Line(l.productId(), l.sku(), l.title(), l.sellerName(), l.unitPriceMinor(),
                        l.quantity(), l.unitPriceMinor() * l.quantity()))
                .toList();
        OrderView.Payment payment = null;
        if (order.currentAttemptId() != null) {
            AttemptRow attempt = jdbc.sql("""
                            SELECT id, method, status, decline_reason, pix_copy_paste, pix_expires_at
                            FROM payment_attempt WHERE id = :id
                            """)
                    .param("id", order.currentAttemptId()).query(AttemptRow.class).single();
            // A Pix code is shown only while the order can be paid with it.
            boolean payable = order.status() == OrderStatus.AWAITING_PAYMENT || order.status() == OrderStatus.PAYMENT_PENDING;
            OrderView.Pix pix = payable && attempt.status().equals("PIX_PENDING")
                    ? new OrderView.Pix(attempt.pixCopyPaste(), attempt.pixExpiresAt())
                    : null;
            payment = new OrderView.Payment(attempt.id(), attempt.method(), attempt.status(), attempt.declineReason(), pix);
        }
        boolean open = order.status() == OrderStatus.AWAITING_PAYMENT || order.status() == OrderStatus.PAYMENT_PENDING;
        return new OrderView(order.id(), order.status(), new OrderView.Buyer(order.buyerName(), order.buyerEmail()),
                orders.shippingAddress(orderId).orElse(null), lines,
                order.totalMinor(), order.refundedMinor() > 0 ? order.refundedMinor() : null, order.currency(), open ? order.expiresAt() : null, order.declineReason(),
                order.cancelReason(), payment, invoices(order, orderLines), order.createdAt());
    }

    /**
     * Null unless invoicing is on and the order is confirmed (or refunded since): then one entry per seller, in the order of the
     * event's packages, PENDING until the invoicing consumer stores its result. An order without a CPF shows
     * what the consumer would store (SKIPPED, NO_TAX_ID) right away: an order confirmed before invoicing was
     * on, or longer ago than Kafka keeps its event, never gets a row, and would otherwise stay PENDING.
     */
    private List<OrderView.Invoice> invoices(Order order, List<OrderRepository.Line> lines) {
        if (!properties.talao().enabled()
                || (order.status() != OrderStatus.CONFIRMED && order.status() != OrderStatus.REFUNDED)) {
            return null;
        }
        Map<UUID, StoredInvoice> stored = invoices.forOrder(order.id()).stream()
                .collect(Collectors.toMap(StoredInvoice::sellerId, Function.identity()));
        var sellers = new LinkedHashMap<UUID, String>();
        lines.forEach(line -> sellers.putIfAbsent(line.sellerId(), line.sellerName()));
        return sellers.entrySet().stream()
                .sorted(Map.Entry.<UUID, String>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(seller -> {
                    StoredInvoice invoice = stored.get(seller.getKey());
                    if (invoice == null) {
                        return order.buyerTaxId() == null
                                ? new OrderView.Invoice(seller.getKey(), seller.getValue(), "SKIPPED", null, null, null,
                                        NO_TAX_ID)
                                : new OrderView.Invoice(seller.getKey(), seller.getValue(), "PENDING", null, null, null,
                                        null);
                    }
                    return new OrderView.Invoice(seller.getKey(), seller.getValue(), invoice.status().name(),
                            invoice.series(), invoice.number(), invoice.accessKey(), invoice.reason());
                })
                .toList();
    }
}
