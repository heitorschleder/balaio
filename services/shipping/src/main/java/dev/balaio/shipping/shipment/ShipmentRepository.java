package dev.balaio.shipping.shipment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ShipmentRepository {

    public record Event(String status, String note, Instant occurredAt) {}

    private static final String COLUMNS = """
            id, tracking_code, order_id, seller_id, seller_name, recipient, street, number, complement, district,
            city, state, postal_code, items::text AS items, status, courier_id, failure_reason, created_at, updated_at,
            return_to_seller""";

    private final JdbcClient jdbc;

    public ShipmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts a READY_FOR_PICKUP shipment. Returns false, without an error, when the row clashes with an
     * existing one on (order, seller) or on the tracking code; the caller tells the two apart.
     */
    public boolean insert(UUID id, String trackingCode, UUID orderId, OrderConfirmed.Package pkg,
            OrderConfirmed.Address address, String itemsJson) {
        return jdbc.sql("""
                        INSERT INTO shipment (id, tracking_code, order_id, seller_id, seller_name, recipient, street, number,
                            complement, district, city, state, postal_code, items, status)
                        VALUES (:id, :code, :order, :seller, :sellerName, :recipient, :street, :number, :complement,
                            :district, :city, :state, :postalCode, CAST(:items AS jsonb), 'READY_FOR_PICKUP')
                        ON CONFLICT DO NOTHING
                        """)
                .param("id", id).param("code", trackingCode).param("order", orderId)
                .param("seller", pkg.sellerId()).param("sellerName", pkg.sellerName())
                .param("recipient", address.recipient()).param("street", address.street())
                .param("number", address.number()).param("complement", address.complement())
                .param("district", address.district()).param("city", address.city())
                .param("state", address.state()).param("postalCode", address.postalCode())
                .param("items", itemsJson)
                .update() == 1;
    }

    public boolean exists(UUID orderId, UUID sellerId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM shipment WHERE order_id = :o AND seller_id = :s)")
                .param("o", orderId).param("s", sellerId).query(Boolean.class).single();
    }

    public Optional<Shipment> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipment WHERE id = :id").param("id", id)
                .query(Shipment.class).optional();
    }

    public Optional<Shipment> findByCode(String trackingCode) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipment WHERE tracking_code = :c").param("c", trackingCode)
                .query(Shipment.class).optional();
    }

    public List<Shipment> forOrder(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipment WHERE order_id = :o ORDER BY seller_name, id")
                .param("o", orderId).query(Shipment.class).list();
    }

    public List<Shipment> readyForPickup(int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipment WHERE status = 'READY_FOR_PICKUP' ORDER BY created_at, id LIMIT :l")
                .param("l", limit).query(Shipment.class).list();
    }

    /** The courier's packages to pick up or deliver, and those cancelled under them in the last 24 hours. */
    public List<Shipment> activeFor(UUID courierId) {
        return jdbc.sql("""
                        SELECT %s FROM shipment
                        WHERE courier_id = :c
                          AND (status IN ('ASSIGNED', 'PICKED_UP')
                               OR (status = 'CANCELLED' AND updated_at > now() - interval '24 hours'))
                        ORDER BY created_at, id
                        """.formatted(COLUMNS))
                .param("c", courierId).query(Shipment.class).list();
    }

    /**
     * Moves the shipment from {@code from} to {@code to} if it is still in {@code from} (and, when
     * {@code courierId} is given, still assigned to that courier). Returns false when it was not.
     */
    public boolean transition(UUID id, ShipmentStatus from, ShipmentStatus to, UUID requiredCourier, UUID newCourier,
            String failureReason) {
        return jdbc.sql("""
                        UPDATE shipment SET status = :to, courier_id = :newCourier, failure_reason = :reason, updated_at = now()
                        WHERE id = :id AND status = :from
                          AND (CAST(:required AS uuid) IS NULL OR courier_id = CAST(:required AS uuid))
                        """)
                .param("id", id).param("from", from.name()).param("to", to.name())
                .param("required", requiredCourier).param("newCourier", newCourier).param("reason", failureReason)
                .update() == 1;
    }

    public void addEvent(UUID shipmentId, ShipmentStatus status, String note) {
        jdbc.sql("INSERT INTO shipment_event (shipment_id, status, note) VALUES (:s, :status, :note)")
                .param("s", shipmentId).param("status", status.name()).param("note", note).update();
    }

    public List<Event> events(UUID shipmentId) {
        return jdbc.sql("SELECT status, note, occurred_at FROM shipment_event WHERE shipment_id = :s ORDER BY id")
                .param("s", shipmentId).query(Event.class).list();
    }

    /** The order's shipments, locked in id order so concurrent refunds and courier steps cannot deadlock. */
    public List<Shipment> lockForOrder(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipment WHERE order_id = :o ORDER BY id FOR UPDATE")
                .param("o", orderId).query(Shipment.class).list();
    }

    /** Cancels a package no courier has picked up yet; false when it has left the seller since. */
    public boolean cancel(UUID id) {
        return jdbc.sql("""
                        UPDATE shipment SET status = 'CANCELLED', updated_at = now()
                        WHERE id = :id AND status IN ('READY_FOR_PICKUP', 'ASSIGNED')
                        """)
                .param("id", id).update() == 1;
    }

    /** Flags a package that has left the seller to go back; false when it is already flagged. */
    public boolean flagReturn(UUID id) {
        return jdbc.sql("""
                        UPDATE shipment SET return_to_seller = true, updated_at = now()
                        WHERE id = :id AND NOT return_to_seller AND status IN ('PICKED_UP', 'DELIVERED', 'DELIVERY_FAILED')
                        """)
                .param("id", id).update() == 1;
    }
}
