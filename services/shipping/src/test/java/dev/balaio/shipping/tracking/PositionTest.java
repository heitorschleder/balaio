package dev.balaio.shipping.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PositionTest extends IntegrationTestBase {

    static Map<String, Object> point(double lat, double lng, Instant at) {
        return Map.of("lat", lat, "lng", lng, "recordedAt", at.toString(), "accuracyM", 8.5);
    }

    private String code(UUID shipment) {
        return jdbc.sql("SELECT tracking_code FROM shipment WHERE id = :s").param("s", shipment).query(String.class).single();
    }

    private JsonNode track(UUID shipment) {
        return api().get().uri("/tracking/{c}", code(shipment)).retrieve().body(JsonNode.class);
    }

    private UUID inTransit(String key) {
        UUID shipment = shipment();
        act(key, shipment, "claim");
        act(key, shipment, "pickup");
        return shipment;
    }

    @Test
    void acceptsBatchWhileInTransit() {
        String key = courier("Rita Moto");
        UUID shipment = inTransit(key);
        Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(30);

        var response = act(key, shipment, "positions", Map.of("positions",
                List.of(point(-25.4300, -49.2700, t), point(-25.4310, -49.2710, t.plusSeconds(10)),
                        point(-25.4320, -49.2720, t.plusSeconds(20)))));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("accepted").asInt()).isEqualTo(3);
        assertThat(response.getBody().get("duplicates").asInt()).isZero();
        JsonNode position = track(shipment).get("currentPosition");
        assertThat(position.get("lat").asDouble()).isEqualTo(-25.4320);
        assertThat(Instant.parse(position.get("recordedAt").asText())).isEqualTo(t.plusSeconds(20));
    }

    @Test
    void resentAndOutOfOrderBatches() {
        String key = courier("Rita Moto");
        UUID shipment = inTransit(key);
        Instant t1 = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(60);
        Instant t2 = t1.plusSeconds(10);
        Instant t3 = t1.plusSeconds(20);

        act(key, shipment, "positions", Map.of("positions", List.of(point(-25.1, -49.1, t1), point(-25.3, -49.3, t3))));
        var second = act(key, shipment, "positions", Map.of("positions", List.of(point(-25.2, -49.2, t2), point(-25.3, -49.3, t3))));

        assertThat(second.getBody().get("accepted").asInt()).isEqualTo(1);
        assertThat(second.getBody().get("duplicates").asInt()).isEqualTo(1);
        assertThat(track(shipment).get("currentPosition").get("lat").asDouble()).isEqualTo(-25.3);
        assertThat(jdbc.sql("SELECT count(*) FROM courier_position WHERE shipment_id = :s").param("s", shipment)
                .query(Integer.class).single()).isEqualTo(3);
    }

    @Test
    void refusedBeforePickupAndAfterDelivery() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        var body = Map.of("positions", List.of(point(-25.1, -49.1, Instant.now().minusSeconds(5))));
        assertThat(act(key, shipment, "positions", body).getStatusCode().value()).isEqualTo(409);
        act(key, shipment, "pickup");
        act(key, shipment, "deliver");
        assertThat(act(key, shipment, "positions", body).getStatusCode().value()).isEqualTo(409);
        assertThat(act(courier("Other"), shipment, "positions", body).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void invalidPointRejectsBatch() {
        String key = courier("Rita Moto");
        UUID shipment = inTransit(key);
        Instant now = Instant.now();

        var badLat = act(key, shipment, "positions", Map.of("positions",
                List.of(point(-25.1, -49.1, now.minusSeconds(5)), point(91, -49.1, now.minusSeconds(4)))));
        assertThat(badLat.getStatusCode().value()).isEqualTo(422);
        assertThat(badLat.getBody().get("detail").asText()).contains("positions[1]");
        var future = act(key, shipment, "positions", Map.of("positions", List.of(point(-25.1, -49.1, now.plusSeconds(120)))));
        assertThat(future.getStatusCode().value()).isEqualTo(422);
        var stale = act(key, shipment, "positions", Map.of("positions", List.of(point(-25.1, -49.1, now.minusSeconds(25 * 3600)))));
        assertThat(stale.getStatusCode().value()).isEqualTo(422);
        assertThat(act(key, shipment, "positions", Map.of("positions", List.of())).getStatusCode().value()).isEqualTo(422);
        assertThat(jdbc.sql("SELECT count(*) FROM courier_position WHERE shipment_id = :s").param("s", shipment)
                .query(Integer.class).single()).isZero();
    }
}
