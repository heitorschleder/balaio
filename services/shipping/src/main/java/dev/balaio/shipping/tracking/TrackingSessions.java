package dev.balaio.shipping.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentRepository;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/**
 * Open tracking connections, by shipment, and the pushes to them. Changes are pushed only after the
 * transaction that made them commits, so a subscriber never sees a state that was rolled back.
 *
 * <p>The registry lives in this JVM: with more than one shipping instance, a change made on one
 * instance would not reach sockets held by another. Running several instances needs a broadcast
 * channel between them (Redis pub/sub, or a Kafka topic read by every instance); see ADR 0009.
 *
 * <p>Messages: {@code {"type":"snapshot"|"status","shipment":<TrackingView>}} and
 * {@code {"type":"position","position":{lat,lng,accuracyM,recordedAt}}}.
 */
@Component
public class TrackingSessions {

    /** A slow client gets 5 s and 64 KiB of buffered messages before it is disconnected. */
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int BUFFER_SIZE_LIMIT = 64 * 1024;

    private static final Logger log = LoggerFactory.getLogger(TrackingSessions.class);

    private final Map<UUID, Set<WebSocketSession>> byShipment = new ConcurrentHashMap<>();
    private final ShipmentRepository shipments;
    private final TrackingViews views;
    private final ObjectMapper json;

    public TrackingSessions(ShipmentRepository shipments, TrackingViews views, ObjectMapper json) {
        this.shipments = shipments;
        this.views = views;
        this.json = json;
    }

    /**
     * Registers a new connection, then sends it the shipment as it is now. {@code handshake} is only the
     * row the handshake looked up: a change may have committed since, and its push would have found no
     * session. Registering first and reading again afterwards closes that gap. A push may now arrive just
     * before the snapshot; every message carries {@code updatedAt}, so a client keeps the newest.
     */
    void open(WebSocketSession raw, Shipment handshake) {
        var session = new ConcurrentWebSocketSessionDecorator(raw, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT);
        UUID id = handshake.id();
        raw.getAttributes().put(UUID.class.getName(), id);
        byShipment.computeIfAbsent(id, key -> ConcurrentHashMap.newKeySet()).add(session);
        Shipment now = shipments.find(id).orElseThrow();
        if (now.status().finished()) {
            closed(raw);
        }
        send(session, Map.of("type", "snapshot", "shipment", views.of(now)));
        if (now.status().finished()) {
            close(session, CloseStatus.NORMAL);
        }
    }

    void closed(WebSocketSession raw) {
        Object shipmentId = raw.getAttributes().get(UUID.class.getName());
        if (shipmentId != null) {
            byShipment.computeIfPresent((UUID) shipmentId, (id, sessions) -> {
                sessions.removeIf(s -> s.getId().equals(raw.getId()));
                return sessions.isEmpty() ? null : sessions;
            });
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(TrackingChanged change) {
        Set<WebSocketSession> sessions = byShipment.get(change.shipmentId());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        switch (change) {
            case TrackingChanged.Position p -> sessions.forEach(s -> send(s, Map.of("type", "position", "position", p.position())));
            case TrackingChanged.Status st -> {
                Shipment shipment = shipments.find(st.shipmentId()).orElseThrow();
                var message = Map.of("type", "status", "shipment", views.of(shipment));
                sessions.forEach(s -> send(s, message));
                if (shipment.status().finished()) {
                    byShipment.remove(shipment.id());
                    sessions.forEach(s -> close(s, CloseStatus.NORMAL));
                }
            }
        }
    }

    private void send(WebSocketSession session, Object message) {
        try {
            session.sendMessage(new TextMessage(json.writeValueAsString(message)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        } catch (IOException | RuntimeException e) {
            // Includes the decorator's limit exceptions: a client that cannot keep up is dropped.
            log.debug("dropping tracking session {}: {}", session.getId(), e.toString());
            close(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    private void close(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException e) {
            log.debug("closing tracking session {} failed: {}", session.getId(), e.toString());
        }
    }
}
