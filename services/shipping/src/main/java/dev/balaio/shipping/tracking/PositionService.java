package dev.balaio.shipping.tracking;

import dev.balaio.shipping.courier.Courier;
import dev.balaio.shipping.courier.ShipmentWorkflow;
import dev.balaio.shipping.error.ShippingException;
import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Stores GPS points sent by the courier app while a package is on its way. Apps buffer points when
 * offline and resend them, so a batch may repeat points or arrive late; points are keyed by the time
 * the device recorded them, and only a point newer than all stored ones moves the live position.
 */
@Service
public class PositionService {

    public static final int MAX_BATCH = 100;
    static final Duration MAX_AGE = Duration.ofHours(24);
    static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(1);

    /** One point as sent by the app. */
    public record PositionInput(Double lat, Double lng, Instant recordedAt, Double accuracyM) {}

    public record Result(int accepted, int duplicates) {}

    private final ShipmentWorkflow workflow;
    private final PositionRepository positions;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PositionService(ShipmentWorkflow workflow, PositionRepository positions, ApplicationEventPublisher events,
            TransactionTemplate tx, Clock clock) {
        this.workflow = workflow;
        this.positions = positions;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
    }

    public Result record(UUID shipmentId, Courier courier, List<PositionInput> batch) {
        Shipment shipment = workflow.mine(shipmentId, courier);
        if (shipment.status() != ShipmentStatus.PICKED_UP) {
            throw ShippingException.invalidTransition(shipment.status().name(), "sent positions (only after pickup)");
        }
        List<TrackingView.Position> points = validate(batch);
        return Objects.requireNonNull(tx.execute(status -> {
            var previous = positions.latest(shipmentId);
            int accepted = 0;
            for (TrackingView.Position point : points) {
                if (positions.insert(shipmentId, point)) {
                    accepted++;
                }
            }
            TrackingView.Position newest = points.stream().max(Comparator.comparing(TrackingView.Position::recordedAt))
                    .orElseThrow();
            if (previous.isEmpty() || newest.recordedAt().isAfter(previous.get().recordedAt())) {
                events.publishEvent(new TrackingChanged.Position(shipmentId, newest));
            }
            return new Result(accepted, points.size() - accepted);
        }));
    }

    /** The whole batch or nothing: the first invalid point is named by its index. */
    private List<TrackingView.Position> validate(List<PositionInput> batch) {
        if (batch == null || batch.isEmpty() || batch.size() > MAX_BATCH) {
            throw ShippingException.validation("positions must hold 1 to " + MAX_BATCH + " points");
        }
        Instant now = clock.instant();
        var points = new ArrayList<TrackingView.Position>(batch.size());
        for (int i = 0; i < batch.size(); i++) {
            PositionInput p = batch.get(i);
            String where = "positions[" + i + "]";
            if (p == null || p.lat() == null || p.lng() == null || p.recordedAt() == null) {
                throw ShippingException.validation(where + " needs lat, lng and recordedAt");
            }
            if (p.lat() < -90 || p.lat() > 90 || p.lng() < -180 || p.lng() > 180) {
                throw ShippingException.validation(where + " is not a valid coordinate");
            }
            if (p.recordedAt().isAfter(now.plus(MAX_CLOCK_SKEW)) || p.recordedAt().isBefore(now.minus(MAX_AGE))) {
                throw ShippingException.validation(where + ".recordedAt must be within the last 24 hours");
            }
            if (p.accuracyM() != null && (p.accuracyM() < 0 || p.accuracyM().isNaN())) {
                throw ShippingException.validation(where + ".accuracyM must not be negative");
            }
            // Postgres keeps microseconds; truncating here keeps a resent point identical to the stored one.
            points.add(new TrackingView.Position(p.lat(), p.lng(), p.accuracyM(), p.recordedAt().truncatedTo(ChronoUnit.MICROS)));
        }
        return points;
    }
}
