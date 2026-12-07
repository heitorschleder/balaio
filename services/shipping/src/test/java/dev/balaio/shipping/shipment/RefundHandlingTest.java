package dev.balaio.shipping.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;

/** A refunded order stops its packages, or flags those already on their way (E3, ADR 0017). */
class RefundHandlingTest extends IntegrationTestBase {

    private static String orderRefunded(UUID orderId) {
        return "{\"orderId\":\"" + orderId + "\",\"refundedAt\":\"2026-12-07T12:00:00Z\",\"refundedMinor\":12990}";
    }

    private void refund(UUID orderId) {
        publish(UUID.randomUUID().toString(), "order.refunded", orderId.toString(), orderRefunded(orderId));
    }

    /** Publishes a marker order and waits for it: everything published before it on its partition is processed. */
    private void awaitProcessed() {
        UUID marker = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", marker.toString(), orderConfirmed(marker, "Casa Aroma (sample)"));
        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(marker).size() == 1);
    }

    private boolean returnToSeller(UUID shipment) {
        return jdbc.sql("SELECT return_to_seller FROM shipment WHERE id = :id").param("id", shipment)
                .query(Boolean.class).single();
    }

    private List<String> cancelledEvents(UUID orderId) {
        return jdbc.sql("""
                        SELECT payload FROM outbox_message
                        WHERE topic = 'balaio.shipments.v1' AND type = 'shipment.cancelled' AND message_key = :k
                        """)
                .param("k", orderId.toString()).query(String.class).list();
    }

    private JsonNode tracking(UUID shipment) {
        String code = jdbc.sql("SELECT tracking_code FROM shipment WHERE id = :id").param("id", shipment)
                .query(String.class).single();
        return api().get().uri("/tracking/{c}", code).retrieve().body(JsonNode.class);
    }

    @Test
    void refundCancelsPackagesNotPickedUp() throws Exception {
        UUID orderId = UUID.randomUUID();
        List<UUID> ids = shipments(orderId, "Barro Bom (sample)", "Casa Aroma (sample)");
        String key = courier("Rafa");
        assertThat(act(key, ids.get(1), "claim").getStatusCode().value()).isEqualTo(200);

        refund(orderId);

        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(orderId).equals(List.of("CANCELLED", "CANCELLED")));
        assertThat(timeline(ids.get(1))).containsExactly("READY_FOR_PICKUP", "ASSIGNED", "CANCELLED");
        JsonNode view = tracking(ids.get(0));
        assertThat(view.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(view.get("timeline").get(1).get("note").asText()).isEqualTo("ORDER_REFUNDED");
        List<String> events = cancelledEvents(orderId);
        assertThat(events).hasSize(2);
        JsonNode first = JSON.readTree(events.getFirst());
        assertThat(first.get("orderId").asText()).isEqualTo(orderId.toString());
        assertThat(first.hasNonNull("sellerId")).isTrue();
        assertThat(first.hasNonNull("shipmentId")).isTrue();
        assertThat(published(orderId, Duration.ofSeconds(10))).hasSize(2); // the relay sends them
    }

    @Test
    void pickupBeforeRefundFlagsReturn() {
        UUID orderId = UUID.randomUUID();
        UUID id = shipments(orderId, "Casa Aroma (sample)").getFirst();
        String key = courier("Rafa");
        act(key, id, "claim");
        act(key, id, "pickup");

        refund(orderId);

        await().atMost(Duration.ofSeconds(15)).until(() -> returnToSeller(id));
        assertThat(shipmentStatuses(orderId)).containsExactly("PICKED_UP");
        assertThat(cancelledEvents(orderId)).isEmpty();
        JsonNode view = tracking(id);
        assertThat(view.get("returnToSeller").asBoolean()).isTrue();
        JsonNode last = view.get("timeline").get(view.get("timeline").size() - 1);
        assertThat(last.get("status").asText()).isEqualTo("PICKED_UP");
        assertThat(last.get("note").asText()).isEqualTo("RETURN_TO_SELLER");
        JsonNode mine = api().get().uri("/courier/shipments").header("Authorization", "Bearer " + key).retrieve()
                .body(JsonNode.class);
        assertThat(mine.get(0).get("returnToSeller").asBoolean()).isTrue();
        JsonNode list = api().get().uri("/orders/{o}/shipments", orderId).retrieve().body(JsonNode.class);
        assertThat(list.get(0).get("returnToSeller").asBoolean()).isTrue();
    }

    @Test
    void deliveredPackageIsFlaggedNotCancelled() {
        UUID orderId = UUID.randomUUID();
        UUID id = shipments(orderId, "Casa Aroma (sample)").getFirst();
        String key = courier("Rafa");
        act(key, id, "claim");
        act(key, id, "pickup");
        act(key, id, "deliver");

        refund(orderId);

        await().atMost(Duration.ofSeconds(15)).until(() -> returnToSeller(id));
        assertThat(shipmentStatuses(orderId)).containsExactly("DELIVERED");
    }

    @Test
    void redeliveredRefundChangesNothing() {
        UUID orderId = UUID.randomUUID();
        UUID ready = shipments(orderId, "Barro Bom (sample)", "Casa Aroma (sample)").getFirst();
        UUID picked = jdbc.sql("SELECT id FROM shipment WHERE order_id = :o AND id <> :r").param("o", orderId)
                .param("r", ready).query(UUID.class).single();
        String key = courier("Rafa");
        act(key, picked, "claim");
        act(key, picked, "pickup");
        String messageId = UUID.randomUUID().toString();
        publish(messageId, "order.refunded", orderId.toString(), orderRefunded(orderId));
        publish(messageId, "order.refunded", orderId.toString(), orderRefunded(orderId));
        refund(orderId); // the same refund under another message id

        awaitProcessed();
        assertThat(cancelledEvents(orderId)).hasSize(1);
        assertThat(timeline(ready)).containsExactly("READY_FOR_PICKUP", "CANCELLED");
        assertThat(timeline(picked)).containsExactly("READY_FOR_PICKUP", "ASSIGNED", "PICKED_UP", "PICKED_UP");
    }

    @Test
    void refundOfAnOrderWithoutShipmentsIsHarmless() {
        UUID orderId = UUID.randomUUID();
        refund(orderId);
        publish(UUID.randomUUID().toString(), "order.refunded", orderId.toString(), "not json");
        awaitProcessed();
        assertThat(shipmentStatuses(orderId)).isEmpty();
    }

    @Test
    void courierSeesCancelledShipmentAndCannotPickItUp() {
        UUID orderId = UUID.randomUUID();
        UUID id = shipments(orderId, "Casa Aroma (sample)").getFirst();
        String key = courier("Rafa");
        act(key, id, "claim");

        refund(orderId);
        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(orderId).equals(List.of("CANCELLED")));

        JsonNode mine = api().get().uri("/courier/shipments").header("Authorization", "Bearer " + key).retrieve()
                .body(JsonNode.class);
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("status").asText()).isEqualTo("CANCELLED");
        var pickup = act(key, id, "pickup");
        assertThat(pickup.getStatusCode().value()).isEqualTo(409);
        assertThat(act(key, id, "release").getStatusCode().value()).isEqualTo(409);
        JsonNode available = api().get().uri("/courier/shipments/available").header("Authorization", "Bearer " + key)
                .retrieve().body(JsonNode.class);
        for (JsonNode s : available) {
            assertThat(s.get("id").asText()).isNotEqualTo(id.toString());
        }
    }

    /** Records on balaio.shipments.v1 for the order within {@code wait}. */
    private List<String> published(UUID orderId, Duration wait) {
        var config = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var found = new ArrayList<String>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("balaio.shipments.v1"));
            Instant end = Instant.now().plus(wait);
            while (Instant.now().isBefore(end) && found.size() < 2) {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (orderId.toString().equals(record.key())) {
                        found.add(record.value());
                    }
                }
            }
        }
        return found;
    }
}
