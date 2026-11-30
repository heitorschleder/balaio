package dev.balaio.orders.order;

import dev.balaio.orders.error.OrdersException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Builds {@link OrderView}s from the order, its lines and its current payment attempt. */
@Component
public class OrderViews {

    private record AttemptRow(UUID id, String method, String status, String declineReason, String pixCopyPaste,
            Instant pixExpiresAt) {}

    private final OrderRepository orders;
    private final JdbcClient jdbc;

    public OrderViews(OrderRepository orders, JdbcClient jdbc) {
        this.orders = orders;
        this.jdbc = jdbc;
    }

    public OrderView get(UUID orderId) {
        Order order = orders.find(orderId)
                .orElseThrow(() -> OrdersException.notFound("order " + orderId + " does not exist"));
        var lines = orders.lines(orderId).stream()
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
                order.totalMinor(), order.currency(), open ? order.expiresAt() : null, order.declineReason(),
                order.cancelReason(), payment, order.createdAt());
    }
}
