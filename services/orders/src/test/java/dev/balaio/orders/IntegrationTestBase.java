package dev.balaio.orders;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;

/**
 * One Postgres 16 container and in-memory fakes of the catalog and of vintem, shared by every
 * integration test in the JVM. Tests isolate themselves with fresh products, carts and orders.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"orders.admin-token=" + IntegrationTestBase.ADMIN_TOKEN,
                "orders.vintem.api-key=vk_test_OrdersTestKey",
                "orders.buyers.bcrypt-strength=4",
                "orders.vintem.webhook-secret=" + IntegrationTestBase.WEBHOOK_SECRET,
                // Tests drive the reconciler by hand.
                "orders.reconciler.enabled=false"})
public abstract class IntegrationTestBase {

    protected static final String ADMIN_TOKEN = "test-admin-token";
    protected static final String WEBHOOK_SECRET = "whsec_dGVzdC13ZWJob29rLXNlY3JldC1mb3Itb3JkZXJz";

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    protected static final FakeCatalog CATALOG = new FakeCatalog();
    protected static final FakeVintem VINTEM = new FakeVintem();

    @ServiceConnection
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void fakes(DynamicPropertyRegistry registry) {
        registry.add("orders.catalog.url", CATALOG::url);
        registry.add("orders.vintem.base-url", VINTEM::url);
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @BeforeEach
    void resetFakes() {
        CATALOG.reset();
        VINTEM.reset();
    }

    protected void stock(java.util.UUID productId, int available) {
        jdbc.sql("""
                        INSERT INTO stock (product_id, available) VALUES (:p, :a)
                        ON CONFLICT (product_id) DO UPDATE SET available = EXCLUDED.available
                        """)
                .param("p", productId).param("a", available).update();
    }

    protected int available(java.util.UUID productId) {
        return jdbc.sql("SELECT available FROM stock WHERE product_id = :p").param("p", productId)
                .query(Integer.class).single();
    }

    /** A checked-out order for {@code quantity} units of a new product; returns the order id. */
    protected java.util.UUID order(long priceMinor, int quantity) {
        var product = CATALOG.add("Produto " + priceMinor, priceMinor);
        stock(product.id(), 10);
        var cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, product.id(), quantity);
        var order = api().post().uri("/carts/{c}/checkout", cart).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(TestCarts.buyer()).retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
        return java.util.UUID.fromString(order.get("id").asText());
    }

    protected static java.util.Map<String, Object> card(String number) {
        return java.util.Map.of("method", "CARD", "card", java.util.Map.of("number", number, "expMonth", 12,
                "expYear", 2030, "cvc", "123", "holderName", "Ana Lima"));
    }

    protected static java.util.Map<String, Object> pix() {
        return java.util.Map.of("method", "PIX");
    }

    protected org.springframework.http.ResponseEntity<com.fasterxml.jackson.databind.JsonNode> pay(java.util.UUID orderId,
            String key, Object body) {
        var request = api().post().uri("/orders/{id}/payments", orderId)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(body);
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return request.retrieve().toEntity(com.fasterxml.jackson.databind.JsonNode.class);
    }

    protected com.fasterxml.jackson.databind.JsonNode getOrder(java.util.UUID orderId) {
        return api().get().uri("/orders/{id}", orderId).retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
    }

    /** Makes every scheduled check due now, as if its wait had passed. */
    protected void makeChecksDue() {
        jdbc.sql("UPDATE payment_attempt SET next_check_at = now() - interval '1 second' WHERE next_check_at IS NOT NULL")
                .update();
    }

    protected void expire(java.util.UUID orderId) {
        jdbc.sql("UPDATE customer_order SET expires_at = now() - interval '1 second' WHERE id = :id")
                .param("id", orderId).update();
    }

    protected String attemptStatus(java.util.UUID orderId) {
        return jdbc.sql("SELECT status FROM payment_attempt WHERE order_id = :o ORDER BY created_at DESC LIMIT 1")
                .param("o", orderId).query(String.class).single();
    }

    /** Delivers a signed Vintém webhook for {@code payment}, as Vintém would right after the change. */
    protected org.springframework.http.ResponseEntity<com.fasterxml.jackson.databind.JsonNode> sendWebhook(String type,
            dev.vintem.sdk.model.Payment payment) {
        try {
            java.util.UUID eventId = java.util.UUID.randomUUID();
            String body = dev.vintem.sdk.VintemJson.newObjectMapper().writeValueAsString(
                    new dev.vintem.sdk.webhook.WebhookEvent(eventId, type, java.time.Instant.now(), payment, null));
            long timestamp = java.time.Instant.now().getEpochSecond();
            return api().post().uri("/webhooks/vintem").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .header("webhook-id", eventId.toString())
                    .header("webhook-timestamp", Long.toString(timestamp))
                    .header("webhook-signature",
                            dev.vintem.sdk.webhook.Webhooks.sign(WEBHOOK_SECRET, eventId.toString(), timestamp, body))
                    .body(body).retrieve().toEntity(com.fasterxml.jackson.databind.JsonNode.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A client for this app that returns 4xx/5xx responses instead of throwing. */
    protected RestClient api() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> {})
                .build();
    }
}
