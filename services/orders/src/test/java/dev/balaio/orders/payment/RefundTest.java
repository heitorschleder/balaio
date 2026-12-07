package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.orders.IntegrationTestBase;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.webhook.WebhookEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A refund made in Vintém (Prosa, the dashboard) reaches the order (E3, ADR 0017). */
class RefundTest extends IntegrationTestBase {

    @Autowired
    Reconciler reconciler;

    private final ObjectMapper json = new ObjectMapper();

    private Payment paidPix(UUID orderId) {
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(202);
        Payment paid = VINTEM.payPix(VINTEM.all().getLast().id());
        sendWebhook(WebhookEvent.PAYMENT_CAPTURED, paid);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        return paid;
    }

    private void makeRefundCheckDue(UUID orderId) {
        jdbc.sql("UPDATE customer_order SET refund_check_at = now() - interval '1 second' WHERE id = :id")
                .param("id", orderId).update();
    }

    private long refundedMinor(UUID orderId) {
        return jdbc.sql("SELECT refunded_minor FROM customer_order WHERE id = :id").param("id", orderId)
                .query(Long.class).single();
    }

    private List<String> refundedEvents(UUID orderId) {
        return jdbc.sql("SELECT payload FROM outbox_message WHERE message_key = :k AND type = 'order.refunded'")
                .param("k", orderId.toString()).query(String.class).list();
    }

    private Instant refundCheckAt(UUID orderId) {
        return jdbc.sql("SELECT refund_check_at FROM customer_order WHERE id = :id").param("id", orderId)
                .query(Instant.class).optional().orElse(null);
    }

    @Test
    void fullRefundMovesOrderToRefundedAndQueuesEvent() throws Exception {
        UUID orderId = order(12990, 1);
        Payment paid = paidPix(orderId);

        VINTEM.refundExternally(paid.id(), 12990);
        makeRefundCheckDue(orderId);
        reconciler.runOnce(); // no webhook: polling finds it

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refundedMinor(orderId)).isEqualTo(12990);
        List<String> events = refundedEvents(orderId);
        assertThat(events).hasSize(1);
        JsonNode event = json.readTree(events.getFirst());
        assertThat(event.get("orderId").asText()).isEqualTo(orderId.toString());
        assertThat(event.get("refundedMinor").asLong()).isEqualTo(12990);
        assertThat(refundCheckAt(orderId)).isNull();
    }

    @Test
    void partialRefundsAccumulateThenFull() {
        UUID orderId = order(5000, 1);
        Payment paid = paidPix(orderId);

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), 1000));
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(refundedMinor(orderId)).isEqualTo(1000);

        Payment second = VINTEM.refundExternally(paid.id(), 1500);
        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, second);
        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.payment(paid.id())); // a later read of the same state
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(refundedMinor(orderId)).isEqualTo(2500);
        assertThat(refundedEvents(orderId)).isEmpty();

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), 2500));
        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, second); // an older event arriving late changes nothing
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refundedMinor(orderId)).isEqualTo(5000);
        assertThat(refundedEvents(orderId)).hasSize(1);
    }

    @Test
    void refundSeenBeforePaidConfirmsThenRefunds() {
        UUID orderId = order(7000, 1);
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(202);
        Payment charge = VINTEM.all().getLast();
        VINTEM.payPix(charge.id());
        Payment refunded = VINTEM.refundExternally(charge.id(), 7000);

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, refunded); // the paid event never arrived

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refundedMinor(orderId)).isEqualTo(7000);
        assertThat(refundedEvents(orderId)).hasSize(1);
        long confirmed = jdbc.sql("SELECT count(*) FROM outbox_message WHERE message_key = :k AND type = 'order.confirmed'")
                .param("k", orderId.toString()).query(Long.class).single();
        assertThat(confirmed).isEqualTo(1);
        assertThat(VINTEM.refunds()).isEmpty();
    }

    @Test
    void balaioOwnRefundOfLatePixLeavesCancelledOrder() {
        UUID orderId = order(12990, 1);
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(202);
        Payment charge = VINTEM.all().getLast();
        api().post().uri("/orders/{id}/cancel", orderId).retrieve().toBodilessEntity();
        VINTEM.payPix(charge.id());
        makeChecksDue();
        reconciler.runOnce(); // refunds the late payment

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.payment(charge.id()));

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(refundedMinor(orderId)).isZero();
        assertThat(refundedEvents(orderId)).isEmpty();
        assertThat(refundCheckAt(orderId)).isNull();
    }

    @Test
    void confirmedOrderIsPolledForRefundsWhileRecent() {
        UUID orderId = order(3000, 1);
        paidPix(orderId);
        Instant next = refundCheckAt(orderId);
        assertThat(next).isBetween(Instant.now().plus(Duration.ofSeconds(30)), Instant.now().plus(Duration.ofMinutes(2)));

        // Nothing changed: checked again later.
        makeRefundCheckDue(orderId);
        reconciler.runOnce();
        assertThat(refundCheckAt(orderId)).isAfter(Instant.now());

        // A payment older than the refund watch is no longer polled.
        jdbc.sql("UPDATE payment_attempt SET created_at = now() - interval '31 days' WHERE order_id = :o")
                .param("o", orderId).update();
        makeRefundCheckDue(orderId);
        reconciler.runOnce();
        assertThat(refundCheckAt(orderId)).isNull();
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void orderViewShowsRefundedAmount() {
        UUID orderId = order(5000, 1);
        Payment paid = paidPix(orderId);
        assertThat(getOrder(orderId).has("refundedMinor")).isFalse();

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), 1200));
        JsonNode partly = getOrder(orderId);
        assertThat(partly.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(partly.get("refundedMinor").asLong()).isEqualTo(1200);

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), 3800));
        JsonNode refunded = getOrder(orderId);
        assertThat(refunded.get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refunded.get("refundedMinor").asLong()).isEqualTo(5000);
        assertThat(refunded.get("payment").get("status").asText()).isEqualTo("REFUNDED");
    }

    @Test
    void refundedOrderCannotBePaidAgain() {
        UUID orderId = order(2000, 1);
        Payment paid = paidPix(orderId);
        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(paid.id(), 2000));

        var response = pay(orderId, "k2", pix());

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("type").asText()).endsWith("/order-refunded");
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }

    @Test
    void migrationSchedulesOrdersWhoseRefundArrivedBeforeThisChange() throws Exception {
        UUID orderId = order(4000, 1);
        Payment paid = paidPix(orderId);
        VINTEM.refundExternally(paid.id(), 4000);
        // As the code before V5 left it: the webhook moved the attempt to REFUNDED, the order stayed CONFIRMED.
        jdbc.sql("UPDATE payment_attempt SET status = 'REFUNDED' WHERE order_id = :o").param("o", orderId).update();
        jdbc.sql("UPDATE customer_order SET refund_check_at = NULL WHERE id = :o").param("o", orderId).update();

        String migration = new String(getClass().getResourceAsStream("/db/migration/V5__refunds.sql").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        int start = migration.indexOf("UPDATE customer_order o SET refund_check_at");
        jdbc.sql(migration.substring(start, migration.indexOf(';', start))).update();
        assertThat(jdbc.sql("SELECT refund_check_at FROM customer_order WHERE id = :o").param("o", orderId)
                .query(java.time.OffsetDateTime.class).optional()).isPresent();
        makeRefundCheckDue(orderId);
        reconciler.runOnce();

        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("REFUNDED");
        assertThat(refundedEvents(orderId)).hasSize(1);
    }
}
