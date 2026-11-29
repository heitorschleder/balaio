package dev.balaio.shipping.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heitorschleder.reliability.inbox.Inbox;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns {@code order.confirmed} into shipments. The inbox mark and the shipments commit together, so a
 * redelivered record (relay resend, rebalance) is dropped; the unique (order, seller) key covers the
 * same order published twice under different message ids.
 */
@Component
class OrderConfirmedListener {

    static final String CONSUMER = "shipping";

    private static final Logger log = LoggerFactory.getLogger(OrderConfirmedListener.class);

    private final ShipmentCreator creator;
    private final Inbox inbox;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    OrderConfirmedListener(ShipmentCreator creator, Inbox inbox, ObjectMapper json, TransactionTemplate tx) {
        this.creator = creator;
        this.inbox = inbox;
        this.json = json;
        this.tx = tx;
    }

    @KafkaListener(topics = "balaio.orders.v1", groupId = CONSUMER)
    void on(ConsumerRecord<String, String> record) {
        if (!"order.confirmed".equals(header(record, "message-type"))) {
            return;
        }
        String messageId = header(record, "message-id");
        if (messageId == null || messageId.isBlank()) {
            throw new MalformedEventException("order.confirmed without a message-id header");
        }
        OrderConfirmed event = parse(record.value());
        tx.executeWithoutResult(status -> {
            if (inbox.firstDelivery(CONSUMER, messageId)) {
                int created = creator.create(event);
                log.info("order {} confirmed: {} shipment(s) created", event.orderId(), created);
            }
        });
    }

    private OrderConfirmed parse(String value) {
        try {
            return json.readValue(value, OrderConfirmed.class).validate();
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("order.confirmed is not valid JSON", e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
