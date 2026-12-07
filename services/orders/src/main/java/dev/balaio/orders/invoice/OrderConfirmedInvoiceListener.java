package dev.balaio.orders.invoice;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.orders.error.MalformedEventException;
import dev.balaio.orders.order.OrderEvents;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Issues invoices when an order is confirmed. It reads the orders service's own topic in its own group, so
 * confirming an order never waits on Talão: Talão being down delays invoices, not orders. Only the order id
 * is taken from the event; everything else (the buyer's CPF above all, which never goes on Kafka) is read
 * from this service's database. No inbox: the (order, seller) row is what makes a redelivery a no-op.
 */
@Component
@ConditionalOnInvoicing
class OrderConfirmedInvoiceListener {

    static final String CONSUMER = "invoicing";

    private final InvoiceIssuer issuer;
    private final ObjectMapper json;

    OrderConfirmedInvoiceListener(InvoiceIssuer issuer, ObjectMapper json) {
        this.issuer = issuer;
        this.json = json;
    }

    @KafkaListener(topics = OrderEvents.TOPIC, groupId = CONSUMER)
    void on(ConsumerRecord<String, String> record) {
        if (!OrderEvents.ORDER_CONFIRMED.equals(header(record, "message-type"))) {
            return;
        }
        issuer.issueFor(orderId(record.value()));
    }

    private UUID orderId(String value) {
        if (value == null) {
            throw new MalformedEventException("order.confirmed without a payload");
        }
        try {
            JsonNode id = json.readTree(value).path("orderId");
            if (!id.isTextual()) {
                throw new MalformedEventException("order.confirmed without an orderId");
            }
            return UUID.fromString(id.asText());
        } catch (JsonProcessingException e) {
            throw new MalformedEventException("order.confirmed is not valid JSON", e);
        } catch (IllegalArgumentException e) {
            throw new MalformedEventException("order.confirmed has an orderId that is not a UUID", e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
