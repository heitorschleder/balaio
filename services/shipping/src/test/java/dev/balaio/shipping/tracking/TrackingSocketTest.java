package dev.balaio.shipping.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

class TrackingSocketTest extends IntegrationTestBase {

    /** Collects messages and the close status of one connection. */
    static final class Recorder extends TextWebSocketHandler {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            messages.add(message.getPayload());
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closed.complete(status);
        }

        JsonNode next() throws Exception {
            String message = messages.poll(5, TimeUnit.SECONDS);
            assertThat(message).as("a message within 5 s").isNotNull();
            return JSON.readTree(message);
        }
    }

    private String code(UUID shipment) {
        return jdbc.sql("SELECT tracking_code FROM shipment WHERE id = :s").param("s", shipment).query(String.class).single();
    }

    private Recorder connect(String code) throws Exception {
        var recorder = new Recorder();
        new StandardWebSocketClient().execute(recorder, "ws://localhost:" + port + "/ws/tracking/" + code).get(5, TimeUnit.SECONDS);
        return recorder;
    }

    private Map<String, Object> positions(Instant... times) {
        return Map.of("positions", java.util.Arrays.stream(times)
                .map(t -> PositionTest.point(-25.43, -49.27, t)).toList());
    }

    @Test
    void snapshotOnConnect() throws Exception {
        UUID shipment = shipment();
        var socket = connect(code(shipment));

        JsonNode first = socket.next();

        assertThat(first.get("type").asText()).isEqualTo("snapshot");
        assertThat(first.get("shipment").get("trackingCode").asText()).isEqualTo(code(shipment));
        assertThat(first.get("shipment").get("status").asText()).isEqualTo("READY_FOR_PICKUP");
    }

    @Test
    void pushesStatusAndPositions() throws Exception {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        var socket = connect(code(shipment));
        socket.next(); // snapshot

        act(key, shipment, "claim");
        act(key, shipment, "pickup");
        act(key, shipment, "positions", positions(Instant.now().minusSeconds(2)));

        JsonNode assigned = socket.next();
        assertThat(assigned.get("type").asText()).isEqualTo("status");
        assertThat(assigned.get("shipment").get("status").asText()).isEqualTo("ASSIGNED");
        assertThat(socket.next().get("shipment").get("status").asText()).isEqualTo("PICKED_UP");
        JsonNode position = socket.next();
        assertThat(position.get("type").asText()).isEqualTo("position");
        assertThat(position.get("position").get("lat").asDouble()).isEqualTo(-25.43);
    }

    @Test
    void closesAfterDelivery() throws Exception {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        act(key, shipment, "pickup");
        var socket = connect(code(shipment));
        socket.next(); // snapshot

        act(key, shipment, "deliver");

        JsonNode last = socket.next();
        assertThat(last.get("shipment").get("status").asText()).isEqualTo("DELIVERED");
        assertThat(socket.closed.get(5, TimeUnit.SECONDS).getCode()).isEqualTo(1000);
    }

    @Test
    void unknownCodeCloses4404() throws Exception {
        var socket = connect("BL2345678923");
        assertThat(socket.closed.get(5, TimeUnit.SECONDS).getCode()).isEqualTo(4404);
        var malformed = connect("nope");
        assertThat(malformed.closed.get(5, TimeUnit.SECONDS).getCode()).isEqualTo(4404);
    }

    @Test
    void olderPositionIsNotPushed() throws Exception {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        act(key, shipment, "pickup");
        var socket = connect(code(shipment));
        socket.next(); // snapshot
        Instant t2 = Instant.now().minusSeconds(5);

        act(key, shipment, "positions", positions(t2));
        act(key, shipment, "positions", positions(t2.minusSeconds(10)));

        assertThat(socket.next().get("type").asText()).isEqualTo("position");
        assertThat(socket.messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void finishedShipmentSendsSnapshotAndCloses() throws Exception {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        for (String action : List.of("claim", "pickup", "deliver")) {
            act(key, shipment, action);
        }
        var socket = connect(code(shipment));
        assertThat(socket.next().get("shipment").get("status").asText()).isEqualTo("DELIVERED");
        assertThat(socket.closed.get(5, TimeUnit.SECONDS).getCode()).isEqualTo(1000);
    }
}
