package dev.balaio.shipping.courier;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class CourierFlowTest extends IntegrationTestBase {

    @Test
    void happyPath() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();

        var claimed = act(key, shipment, "claim");
        assertThat(claimed.getStatusCode().value()).isEqualTo(200);
        assertThat(claimed.getBody().get("status").asText()).isEqualTo("ASSIGNED");
        // The courier sees the full address: they have to get there.
        assertThat(claimed.getBody().get("address").get("street").asText()).isEqualTo("Rua das Flores");
        assertThat(claimed.getBody().get("items").get(0).get("quantity").asInt()).isEqualTo(2);
        var mine = api().get().uri("/courier/shipments").header("Authorization", "Bearer " + key).retrieve().body(JsonNode.class);
        assertThat(mine).hasSize(1);

        assertThat(act(key, shipment, "pickup").getBody().get("status").asText()).isEqualTo("PICKED_UP");
        assertThat(act(key, shipment, "deliver").getBody().get("status").asText()).isEqualTo("DELIVERED");

        assertThat(timeline(shipment)).containsExactly("READY_FOR_PICKUP", "ASSIGNED", "PICKED_UP", "DELIVERED");
        var after = api().get().uri("/courier/shipments").header("Authorization", "Bearer " + key).retrieve().body(JsonNode.class);
        assertThat(after).isEmpty();
    }

    @Test
    void repeatedTransitionIsIdempotent() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        assertThat(act(key, shipment, "claim").getStatusCode().value()).isEqualTo(200);
        assertThat(act(key, shipment, "claim").getStatusCode().value()).isEqualTo(200);
        assertThat(act(key, shipment, "pickup").getStatusCode().value()).isEqualTo(200);
        assertThat(act(key, shipment, "pickup").getStatusCode().value()).isEqualTo(200);
        assertThat(timeline(shipment)).containsExactly("READY_FOR_PICKUP", "ASSIGNED", "PICKED_UP");
    }

    @Test
    void parallelClaimsHaveOneWinner() throws Exception {
        UUID shipment = shipment();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            keys.add(courier("Courier " + i));
        }
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<JsonNode>> results = new ArrayList<>();
            List<Future<Integer>> statuses = new ArrayList<>();
            for (String key : keys) {
                statuses.add(pool.submit(() -> {
                    start.await();
                    return act(key, shipment, "claim").getStatusCode().value();
                }));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (var status : statuses) {
                codes.add(status.get());
            }
            assertThat(codes).containsOnly(200, 409);
            assertThat(codes.stream().filter(c -> c == 200).count()).isEqualTo(1);
        } finally {
            pool.shutdown();
        }
        assertThat(timeline(shipment)).containsExactly("READY_FOR_PICKUP", "ASSIGNED");
        var taken = act(courier("Late"), shipment, "claim");
        assertThat(taken.getBody().get("type").asText()).endsWith("/shipment-taken");
    }

    @Test
    void othersCannotTouchMyShipment() {
        String a = courier("A");
        String b = courier("B");
        UUID shipment = shipment();
        act(a, shipment, "claim");
        assertThat(act(b, shipment, "pickup").getStatusCode().value()).isEqualTo(404);
        assertThat(act(b, shipment, "release").getStatusCode().value()).isEqualTo(404);
        assertThat(act(a, UUID.randomUUID(), "pickup").getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void illegalTransitions() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        var early = act(key, shipment, "deliver");
        assertThat(early.getStatusCode().value()).isEqualTo(409);
        assertThat(early.getBody().get("type").asText()).endsWith("/invalid-transition");
        act(key, shipment, "pickup");
        assertThat(act(key, shipment, "fail", Map.of("reason", "LOST")).getStatusCode().value()).isEqualTo(422);
        var failed = act(key, shipment, "fail", Map.of("reason", "RECIPIENT_ABSENT"));
        assertThat(failed.getBody().get("status").asText()).isEqualTo("DELIVERY_FAILED");
        assertThat(act(key, shipment, "deliver").getStatusCode().value()).isEqualTo(409);
        var note = jdbc.sql("SELECT note FROM shipment_event WHERE shipment_id = :s ORDER BY id DESC LIMIT 1")
                .param("s", shipment).query(String.class).single();
        assertThat(note).isEqualTo("RECIPIENT_ABSENT");
    }

    @Test
    void releaseReturnsToPool() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        var released = act(key, shipment, "release");
        assertThat(released.getStatusCode().value()).isEqualTo(200);
        assertThat(released.getBody().get("status").asText()).isEqualTo("READY_FOR_PICKUP");
        var available = api().get().uri("/courier/shipments/available?limit=100").header("Authorization", "Bearer " + key)
                .retrieve().body(JsonNode.class);
        assertThat(available.findValuesAsText("id")).contains(shipment.toString());
        assertThat(available.get(0).has("street")).isFalse();
        // The tracking code follows the package live; only the courier who claims it gets it.
        assertThat(available.get(0).has("trackingCode")).isFalse();
        assertThat(act(courier("Other"), shipment, "claim").getStatusCode().value()).isEqualTo(200);
    }
}
