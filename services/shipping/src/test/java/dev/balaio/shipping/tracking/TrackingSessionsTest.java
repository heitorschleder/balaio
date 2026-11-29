package dev.balaio.shipping.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.balaio.shipping.IntegrationTestBase;
import dev.balaio.shipping.shipment.ShipmentRepository;
import java.net.URI;
import java.util.HashMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class TrackingSessionsTest extends IntegrationTestBase {

    @Autowired
    TrackingSessions sessions;

    @Autowired
    ShipmentRepository shipments;

    @Test
    void connectionRacingTheLastStatusChangeIsStillClosed() throws Exception {
        String key = courier("Rita Moto");
        UUID id = shipment();
        act(key, id, "claim");
        act(key, id, "pickup");
        var staleRead = shipments.find(id).orElseThrow(); // what the handshake read: PICKED_UP
        act(key, id, "deliver"); // commits before the session is registered: its push finds nobody

        var session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("s1");
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(new HashMap<>());
        when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/tracking/x"));
        sessions.open(session, staleRead);

        var sent = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, atLeastOnce()).sendMessage(sent.capture());
        assertThat(JSON.readTree(sent.getValue().getPayload()).get("shipment").get("status").asText()).isEqualTo("DELIVERED");
        verify(session).close(CloseStatus.NORMAL);
    }
}
