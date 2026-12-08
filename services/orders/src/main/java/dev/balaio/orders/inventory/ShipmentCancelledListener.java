package dev.balaio.orders.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.orders.error.MalformedEventException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shipping cancels a refunded order's packages that no courier picked up and says so on its topic (ADR 0017);
 * their units go back on sale here. Only the order and seller ids are read from the event: what to return comes
 * from this service's reservations. No inbox: a reservation is returned at most once.
 */
@Component
class ShipmentCancelledListener {

    static final String CONSUMER = "restock";
    static final String TOPIC = "balaio.shipments.v1";
    static final String SHIPMENT_CANCELLED = "shipment.cancelled";

    private static final Logger log = LoggerFactory.getLogger(ShipmentCancelledListener.class);

    private final StockRepository stock;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    ShipmentCancelledListener(StockRepository stock, ObjectMapper json, TransactionTemplate tx) {
        this.stock = stock;
        this.json = json;
        this.tx = tx;
    }

    @KafkaListener(topics = TOPIC, groupId = CONSUMER)
    void on(ConsumerRecord<String, String> record) {
        Header type = record.headers().lastHeader("message-type");
        if (type == null || !SHIPMENT_CANCELLED.equals(new String(type.value(), StandardCharsets.UTF_8))) {
            return;
        }
        JsonNode event = parse(record.value());
        UUID orderId = id(event, "orderId");
        UUID sellerId = id(event, "sellerId");
        Integer units = tx.execute(status -> stock.returnPackage(orderId, sellerId));
        log.info("order {} seller {}: package cancelled, {} unit(s) back on sale", orderId, sellerId, units);
    }

    private JsonNode parse(String value) {
        if (value == null) {
            throw new MalformedEventException("shipment.cancelled without a payload");
        }
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("shipment.cancelled is not valid JSON", e);
        }
    }

    private static UUID id(JsonNode event, String field) {
        JsonNode node = event.path(field);
        if (!node.isTextual()) {
            throw new MalformedEventException("shipment.cancelled without " + field);
        }
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException e) {
            throw new MalformedEventException("shipment.cancelled has a " + field + " that is not a UUID", e);
        }
    }
}
