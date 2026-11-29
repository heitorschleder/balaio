package dev.balaio.orders.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import dev.balaio.orders.payment.Reconciler;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class OrderEventsTest extends IntegrationTestBase {

    private static final String APPROVED = "4111111111111111";
    private static final UUID SELLER_A = UUID.fromString("00000000-0000-4000-b000-0000000000a1");
    private static final UUID SELLER_B = UUID.fromString("00000000-0000-4000-b000-0000000000b2");

    @Autowired
    Reconciler reconciler;

    private final ObjectMapper json = new ObjectMapper();

    /** Every record for {@code orderId} published on the topic within {@code wait}. */
    private List<ConsumerRecord<String, String>> records(UUID orderId, Duration wait) {
        var config = Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var found = new ArrayList<ConsumerRecord<String, String>>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("balaio.orders.v1"));
            Instant end = Instant.now().plus(wait);
            while (Instant.now().isBefore(end)) {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (orderId.toString().equals(record.key())) {
                        found.add(record);
                    }
                }
            }
        }
        return found;
    }

    private UUID twoSellerOrder() {
        var coffee = CATALOG.add("Café 500 g", 4590, SELLER_A, "Casa Aroma (sample)");
        var mug = CATALOG.add("Caneca", 3500, SELLER_B, "Barro Bom (sample)");
        stock(coffee.id(), 5);
        stock(mug.id(), 5);
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, coffee.id(), 2);
        TestCarts.setItem(api(), cart, mug.id(), 1);
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(TestCarts.buyer()).retrieve().body(JsonNode.class);
        return UUID.fromString(order.get("id").asText());
    }

    @Test
    void paidOrderPublishesOneConfirmedEvent() throws Exception {
        UUID orderId = twoSellerOrder();
        assertThat(pay(orderId, "k1", card(APPROVED)).getBody().get("status").asText()).isEqualTo("CONFIRMED");
        // Observing the same payment again (a replayed request, a reconciler pass) must not publish again.
        pay(orderId, "k1", card(APPROVED));
        makeChecksDue();
        reconciler.runOnce();

        var records = records(orderId, Duration.ofSeconds(8));

        assertThat(records).hasSize(1);
        var record = records.getFirst();
        assertThat(new String(record.headers().lastHeader("message-type").value(), StandardCharsets.UTF_8))
                .isEqualTo("order.confirmed");
        assertThat(record.headers().lastHeader("message-id")).isNotNull();
        JsonNode event = json.readTree(record.value());
        assertThat(event.get("orderId").asText()).isEqualTo(orderId.toString());
        assertThat(event.get("buyer").get("email").asText()).isEqualTo("ana@example.com");
        assertThat(event.get("shippingAddress").get("state").asText()).isEqualTo("PR");
        assertThat(event.get("shippingAddress").get("postalCode").asText()).isEqualTo("80010000");
        JsonNode packages = event.get("packages");
        assertThat(packages).hasSize(2);
        // Sorted by seller name: "Barro Bom" before "Casa Aroma".
        assertThat(packages.get(0).get("sellerId").asText()).isEqualTo(SELLER_B.toString());
        assertThat(packages.get(0).get("items").get(0).get("title").asText()).isEqualTo("Caneca");
        assertThat(packages.get(1).get("items").get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(packages.get(1).get("items").get(0).get("sku").asText()).startsWith("SKU-");
        assertThat(event.has("confirmedAt")).isTrue();
    }

    @Test
    void unpaidOrderPublishesNothing() {
        UUID orderId = twoSellerOrder();
        var cancel = api().post().uri("/orders/{id}/cancel", orderId).retrieve().toBodilessEntity();
        assertThat(cancel.getStatusCode().is2xxSuccessful()).isTrue();

        assertThat(records(orderId, Duration.ofSeconds(3))).isEmpty();
    }
}
