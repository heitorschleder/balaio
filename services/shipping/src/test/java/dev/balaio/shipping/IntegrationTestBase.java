package dev.balaio.shipping;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;

/** One Postgres 16 and one Kafka container for every integration test in the JVM. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "shipping.admin-token=" + IntegrationTestBase.ADMIN_TOKEN)
public abstract class IntegrationTestBase {

    protected static final String ADMIN_TOKEN = "test-admin-token";
    protected static final String TOPIC = "balaio.orders.v1";

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    protected static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    /** Publishes a record the way the orders outbox relay does (message-id and message-type headers). */
    protected void publish(String messageId, String type, String orderId, String payload) {
        var config = Map.<String, Object>of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (var producer = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            var record = new ProducerRecord<>(TOPIC, orderId, payload);
            record.headers().add("message-id", messageId.getBytes(StandardCharsets.UTF_8));
            record.headers().add("message-type", type.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** An order.confirmed payload with one package per seller name given. */
    protected static String orderConfirmed(UUID orderId, String... sellerNames) {
        try {
            var packages = new java.util.ArrayList<Map<String, Object>>();
            for (String seller : sellerNames) {
                packages.add(Map.of("sellerId", UUID.nameUUIDFromBytes(seller.getBytes(StandardCharsets.UTF_8)).toString(),
                        "sellerName", seller, "items", List.of(Map.of("productId", UUID.randomUUID().toString(),
                                "sku", "SKU-1", "title", "Café 500 g", "quantity", 2))));
            }
            return JSON.writeValueAsString(Map.of("orderId", orderId.toString(), "confirmedAt", "2026-11-29T22:00:00Z",
                    "buyer", Map.of("name", "Ana Lima", "email", "ana@example.com"),
                    "shippingAddress", Map.of("recipient", "Ana Lima", "street", "Rua das Flores", "number", "120",
                            "district", "Centro", "city", "Curitiba", "state", "PR", "postalCode", "80010000"),
                    "packages", packages));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected List<String> shipmentStatuses(UUID orderId) {
        return jdbc.sql("SELECT status FROM shipment WHERE order_id = :o ORDER BY seller_name").param("o", orderId)
                .query(String.class).list();
    }

    /** A client for this app that returns 4xx/5xx responses instead of throwing. */
    protected RestClient api() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> {})
                .build();
    }

    @Autowired
    protected dev.balaio.shipping.shipment.ShipmentCreator creator;

    /** Creates the shipments of a confirmed order directly (no Kafka) and returns their ids, by seller name. */
    protected List<UUID> shipments(UUID orderId, String... sellerNames) {
        try {
            var event = JSON.readValue(orderConfirmed(orderId, sellerNames), dev.balaio.shipping.shipment.OrderConfirmed.class);
            creator.create(event.validate());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return jdbc.sql("SELECT id FROM shipment WHERE order_id = :o ORDER BY seller_name").param("o", orderId)
                .query(UUID.class).list();
    }

    protected UUID shipment() {
        return shipments(UUID.randomUUID(), "Casa Aroma (sample)").getFirst();
    }

    /** Creates a courier through the admin API and returns its API key. */
    protected String courier(String name) {
        var created = api().post().uri("/admin/couriers").header("Authorization", "Bearer " + ADMIN_TOKEN)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(Map.of("name", name))
                .retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
        return created.get("apiKey").asText();
    }

    protected org.springframework.http.ResponseEntity<com.fasterxml.jackson.databind.JsonNode> act(String key, UUID shipment,
            String action) {
        return act(key, shipment, action, null);
    }

    protected org.springframework.http.ResponseEntity<com.fasterxml.jackson.databind.JsonNode> act(String key, UUID shipment,
            String action, Object body) {
        var request = api().post().uri("/courier/shipments/{id}/{action}", shipment, action)
                .header("Authorization", "Bearer " + key);
        if (body != null) {
            request = request.contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(body);
        }
        return request.retrieve().toEntity(com.fasterxml.jackson.databind.JsonNode.class);
    }

    protected List<String> timeline(UUID shipment) {
        return jdbc.sql("SELECT status FROM shipment_event WHERE shipment_id = :s ORDER BY id").param("s", shipment)
                .query(String.class).list();
    }
}
