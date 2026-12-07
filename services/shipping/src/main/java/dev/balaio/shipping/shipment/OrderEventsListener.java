package dev.balaio.shipping.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heitorschleder.reliability.inbox.Inbox;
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
 * Turns {@code order.confirmed} into shipments and applies {@code order.refunded} to them (ADR 0017). Both come
 * from the same topic keyed by order, so a refund is always handled after its order's confirmation. The inbox
 * mark and the changes commit together, so a redelivered record (relay resend, rebalance) is dropped; the unique
 * (order, seller) key and the refund's conditional updates cover the same event published twice under different
 * message ids.
 */
@Component
class OrderEventsListener {

    static final String CONSUMER = "shipping";

    private static final Logger log = LoggerFactory.getLogger(OrderEventsListener.class);

    static final String ORDER_CONFIRMED = "order.confirmed";
    static final String ORDER_REFUNDED = "order.refunded";

    private final ShipmentCreator creator;
    private final RefundHandler refunds;
    private final Inbox inbox;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    OrderEventsListener(ShipmentCreator creator, RefundHandler refunds, Inbox inbox, ObjectMapper json,
            TransactionTemplate tx) {
        this.creator = creator;
        this.refunds = refunds;
        this.inbox = inbox;
        this.json = json;
        this.tx = tx;
    }

    @KafkaListener(topics = "balaio.orders.v1", groupId = CONSUMER)
    void on(ConsumerRecord<String, String> record) {
        String type = header(record, "message-type");
        if (!ORDER_CONFIRMED.equals(type) && !ORDER_REFUNDED.equals(type)) {
            return;
        }
        String messageId = header(record, "message-id");
        if (messageId == null || messageId.isBlank()) {
            throw new MalformedEventException(type + " without a message-id header");
        }
        if (ORDER_REFUNDED.equals(type)) {
            UUID orderId = refundedOrderId(record.value());
            tx.executeWithoutResult(status -> {
                if (inbox.firstDelivery(CONSUMER, messageId)) {
                    refunds.refunded(orderId);
                }
            });
            return;
        }
        OrderConfirmed event = parse(record.value());
        tx.executeWithoutResult(status -> {
            if (inbox.firstDelivery(CONSUMER, messageId)) {
                int created = creator.create(event);
                log.info("order {} confirmed: {} shipment(s) created", event.orderId(), created);
            }
        });
    }

    /** Only the order id is read from {@code order.refunded}. */
    private UUID refundedOrderId(String value) {
        if (value == null) {
            throw new MalformedEventException("order.refunded without a payload");
        }
        try {
            JsonNode id = json.readTree(value).path("orderId");
            if (!id.isTextual()) {
                throw new MalformedEventException("order.refunded without an orderId");
            }
            return UUID.fromString(id.asText());
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("order.refunded is not valid JSON", e);
        } catch (IllegalArgumentException e) {
            throw new MalformedEventException("order.refunded has an orderId that is not a UUID", e);
        }
    }

    /**
     * Anything that goes wrong here is about the payload itself and can never succeed on a retry, so it
     * becomes a {@link MalformedEventException} and the record is skipped. Database work happens later,
     * outside this method, so a database outage is still retried.
     */
    private OrderConfirmed parse(String value) {
        if (value == null) {
            throw new MalformedEventException("order.confirmed without a payload");
        }
        try {
            return json.readValue(value, OrderConfirmed.class).validate();
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("order.confirmed is not valid JSON", e);
        } catch (MalformedEventException e) {
            throw e;
        } catch (RuntimeException e) {
            // For example a null element in packages or items.
            throw new MalformedEventException("order.confirmed has an unexpected shape: " + e, e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
