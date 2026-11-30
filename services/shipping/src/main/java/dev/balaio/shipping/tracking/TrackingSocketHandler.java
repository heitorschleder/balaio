package dev.balaio.shipping.tracking;

import java.io.IOException;
import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/** {@code /ws/tracking/{code}}: a read-only live feed of one shipment. Messages from the client are ignored. */
@Component
class TrackingSocketHandler extends TextWebSocketHandler {

    /** Application close code for an unknown tracking code (4000–4999 are free for applications). */
    static final CloseStatus UNKNOWN_CODE = new CloseStatus(4404, "unknown tracking code");

    private final TrackingController lookup;
    private final TrackingSessions sessions;

    TrackingSocketHandler(TrackingController lookup, TrackingSessions sessions) {
        this.lookup = lookup;
        this.sessions = sessions;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        URI uri = session.getUri();
        String path = uri == null ? "" : uri.getPath();
        String code = path.substring(path.lastIndexOf('/') + 1);
        var shipment = lookup.find(code);
        if (shipment.isEmpty()) {
            session.close(UNKNOWN_CODE);
            return;
        }
        sessions.open(session, shipment.get());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.closed(session);
    }
}
