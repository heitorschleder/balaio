package dev.balaio.orders.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.vintem.sdk.VintemJson;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.webhook.WebhookEvent;
import dev.vintem.sdk.webhook.Webhooks;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class PixPaymentTest extends IntegrationTestBase {

    @Autowired
    Reconciler reconciler;

    private Payment pendingCharge(UUID orderId) {
        assertThat(pay(orderId, "k1", pix()).getStatusCode().value()).isEqualTo(202);
        return VINTEM.all().getLast();
    }

    private ResponseEntity<JsonNode> webhook(UUID eventId, String type, Payment payment, String secret) throws Exception {
        String body = VintemJson.newObjectMapper().writeValueAsString(
                new WebhookEvent(eventId, type, Instant.now(), payment, null));
        long timestamp = Instant.now().getEpochSecond();
        return api().post().uri("/webhooks/vintem").contentType(MediaType.APPLICATION_JSON)
                .header("webhook-id", eventId.toString())
                .header("webhook-timestamp", Long.toString(timestamp))
                .header("webhook-signature", Webhooks.sign(secret, eventId.toString(), timestamp, body))
                .body(body).retrieve().toEntity(JsonNode.class);
    }

    private ResponseEntity<JsonNode> cancel(UUID orderId) {
        return api().post().uri("/orders/{id}/cancel", orderId).retrieve().toEntity(JsonNode.class);
    }

    @Test
    void paidPixConfirmedByPolling() {
        UUID orderId = order(12990, 1);
        Payment charge = pendingCharge(orderId);
        reconciler.runOnce(); // not paid yet, nothing changes
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("PAYMENT_PENDING");

        VINTEM.payPix(charge.id());
        makeChecksDue();
        reconciler.runOnce();

        JsonNode order = getOrder(orderId);
        assertThat(order.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(order.get("payment").get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(order.get("payment").has("pix")).isFalse();
    }

    @Test
    void paidPixConfirmedByWebhook() throws Exception {
        UUID orderId = order(12990, 1);
        Payment paid = VINTEM.payPix(pendingCharge(orderId).id());

        var response = webhook(UUID.randomUUID(), WebhookEvent.PAYMENT_CAPTURED, paid, WEBHOOK_SECRET);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void duplicateWebhookIsHarmless() throws Exception {
        UUID orderId = order(12990, 1);
        Payment paid = VINTEM.payPix(pendingCharge(orderId).id());
        UUID eventId = UUID.randomUUID();
        assertThat(webhook(eventId, WebhookEvent.PAYMENT_CAPTURED, paid, WEBHOOK_SECRET).getStatusCode().value()).isEqualTo(200);
        assertThat(webhook(eventId, WebhookEvent.PAYMENT_CAPTURED, paid, WEBHOOK_SECRET).getStatusCode().value()).isEqualTo(200);
        long events = jdbc.sql("SELECT count(*) FROM webhook_event WHERE id = :id").param("id", eventId)
                .query(Long.class).single();
        assertThat(events).isEqualTo(1);
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void webhookForUnknownPaymentIsAcknowledged() throws Exception {
        UUID orderId = order(12990, 1);
        Payment other = VINTEM.payPix(pendingCharge(orderId).id());
        var foreign = new Payment(UUID.randomUUID(), other.method(), other.status(), other.merchantId(), 100, "BRL", 100, 0,
                "Not ours", null, null, null, other.pix(), other.createdAt(), other.updatedAt());
        assertThat(webhook(UUID.randomUUID(), WebhookEvent.PAYMENT_CAPTURED, foreign, WEBHOOK_SECRET)
                .getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void badSignatureRejected() throws Exception {
        UUID orderId = order(12990, 1);
        Payment paid = VINTEM.payPix(pendingCharge(orderId).id());
        var response = webhook(UUID.randomUUID(), WebhookEvent.PAYMENT_CAPTURED, paid,
                "whsec_c29tZW9uZS1lbHNlcy1zZWNyZXQtMTIzNDU2Nzg5MA==");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("type").asText()).endsWith("/invalid-signature");
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    void pixPaidAfterCancelIsRefunded() {
        UUID orderId = order(12990, 1);
        Payment charge = pendingCharge(orderId);
        var cancelled = cancel(orderId);
        assertThat(cancelled.getStatusCode().value()).isEqualTo(200);
        assertThat(cancelled.getBody().get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.getBody().get("cancelReason").asText()).isEqualTo("BUYER_CANCELLED");

        VINTEM.payPix(charge.id());
        makeChecksDue();
        reconciler.runOnce(); // sees the late payment and refunds it in the same pass

        assertThat(VINTEM.refunds()).containsExactly(charge.id() + ":12990");
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(attemptStatus(orderId)).isEqualTo("REFUNDED");
        makeChecksDue();
        reconciler.runOnce();
        assertThat(VINTEM.refunds()).hasSize(1);
    }

    @Test
    void cancelIsIdempotentAndBlockedWhileCardIsAuthorizing() {
        UUID orderId = order(12990, 1);
        assertThat(cancel(orderId).getStatusCode().value()).isEqualTo(200);
        assertThat(cancel(orderId).getStatusCode().value()).isEqualTo(200);

        UUID other = order(4590, 1);
        VINTEM.failCaptures(true);
        pay(other, "k1", card("4111111111111111"));
        var blocked = cancel(other);
        assertThat(blocked.getStatusCode().value()).isEqualTo(409);
        assertThat(blocked.getBody().get("type").asText()).endsWith("/payment-in-progress");
    }

    @Test
    void pixChargeReturnsCopyPaste() {
        UUID orderId = order(12990, 1);
        var response = pay(orderId, "k1", pix());

        assertThat(response.getStatusCode().value()).isEqualTo(202);
        assertThat(response.getBody().get("status").asText()).isEqualTo("PAYMENT_PENDING");
        var payment = response.getBody().get("payment");
        assertThat(payment.get("method").asText()).isEqualTo("PIX");
        assertThat(payment.get("status").asText()).isEqualTo("PIX_PENDING");
        assertThat(payment.get("pix").get("copyPaste").asText()).startsWith("00020126");
        var charge = VINTEM.all().getFirst();
        assertThat(charge.amountMinor()).isEqualTo(12990);
        // The charge expires with the order's reservation, not after vintem's default 30 minutes.
        assertThat(Duration.between(charge.createdAt(), charge.pix().expiresAt())).isBetween(
                Duration.ofMinutes(14), Duration.ofMinutes(15));
        // Asking again with the same key shows the same charge.
        var again = pay(orderId, "k1", pix());
        assertThat(again.getStatusCode().value()).isEqualTo(202);
        assertThat(VINTEM.createdPayments()).isEqualTo(1);
    }
}
