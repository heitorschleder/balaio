package dev.balaio.shipping.tracking;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PositionRepository {

    private final JdbcClient jdbc;

    public PositionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores the point unless one with the same {@code recordedAt} is already stored; returns whether it was new. */
    public boolean insert(UUID shipmentId, TrackingView.Position position) {
        return jdbc.sql("""
                        INSERT INTO courier_position (shipment_id, recorded_at, lat, lng, accuracy_m)
                        VALUES (:s, :at, :lat, :lng, :accuracy)
                        ON CONFLICT (shipment_id, recorded_at) DO NOTHING
                        """)
                .param("s", shipmentId).param("at", java.sql.Timestamp.from(position.recordedAt()))
                .param("lat", position.lat()).param("lng", position.lng()).param("accuracy", position.accuracyM())
                .update() == 1;
    }

    /** The point recorded last by the device, whatever order the points arrived in. */
    public Optional<TrackingView.Position> latest(UUID shipmentId) {
        return jdbc.sql("""
                        SELECT lat, lng, accuracy_m, recorded_at FROM courier_position
                        WHERE shipment_id = :s ORDER BY recorded_at DESC LIMIT 1
                        """)
                .param("s", shipmentId).query(TrackingView.Position.class).optional();
    }
}
