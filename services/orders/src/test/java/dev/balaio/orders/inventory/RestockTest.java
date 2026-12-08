package dev.balaio.orders.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.FakeCatalog;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import dev.vintem.sdk.webhook.WebhookEvent;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** A package cancelled before pickup puts its units back on sale (E3, ADR 0017). */
class RestockTest extends IntegrationTestBase {

    private static final UUID SELLER_A = UUID.fromString("00000000-0000-4000-b000-0000000000a7");
    private static final UUID SELLER_B = UUID.fromString("00000000-0000-4000-b000-0000000000b7");

    @Autowired
    StockRepository stock;

    @Autowired
    org.springframework.transaction.support.TransactionTemplate tx;

    private FakeCatalog.Product coffee;
    private FakeCatalog.Product mug;
    private UUID orderId;

    @BeforeEach
    void paidTwoSellerOrder() {
        coffee = CATALOG.add("Café 500 g", 4590, SELLER_A, "Casa Aroma (sample)");
        mug = CATALOG.add("Caneca", 3500, SELLER_B, "Barro Bom (sample)");
        stock(coffee.id(), 5);
        stock(mug.id(), 5);
        UUID cart = TestCarts.newCart(api());
        TestCarts.setItem(api(), cart, coffee.id(), 2);
        TestCarts.setItem(api(), cart, mug.id(), 1);
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(TestCarts.buyer()).retrieve().body(JsonNode.class);
        orderId = UUID.fromString(order.get("id").asText());
        assertThat(pay(orderId, "k1", card("4111111111111111")).getBody().get("status").asText()).isEqualTo("CONFIRMED");
    }

    private void refundInFull() {
        var payment = VINTEM.all().getLast();
        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(payment.id(), payment.capturedMinor()));
        assertThat(getOrder(orderId).get("status").asText()).isEqualTo("REFUNDED");
    }

    private int returnPackage(UUID sellerId) {
        return tx.execute(status -> stock.returnPackage(orderId, sellerId));
    }

    private List<String> returnedMovements(UUID productId) {
        return jdbc.sql("SELECT delta || ':' || reason FROM stock_movement WHERE product_id = :p AND kind = 'RETURNED'")
                .param("p", productId).query(String.class).list();
    }

    @Test
    void cancelledPackageReturnsOnlyThatSellersUnits() {
        refundInFull();
        assertThat(available(coffee.id())).isEqualTo(3);

        assertThat(returnPackage(SELLER_A)).isEqualTo(2);

        assertThat(available(coffee.id())).isEqualTo(5);
        assertThat(available(mug.id())).isEqualTo(4);
        assertThat(returnedMovements(coffee.id())).containsExactly("2:refund: package cancelled before pickup");
        assertThat(returnedMovements(mug.id())).isEmpty();
    }

    @Test
    void secondDeliveryReturnsNothing() {
        refundInFull();
        returnPackage(SELLER_A);
        assertThat(returnPackage(SELLER_A)).isZero();
        assertThat(available(coffee.id())).isEqualTo(5);
    }

    @Test
    void orderThatIsNotRefundedKeepsItsUnits() {
        assertThat(returnPackage(SELLER_A)).isZero();
        assertThat(available(coffee.id())).isEqualTo(3);
    }

    @Test
    void listenerRestocksFromEvent() throws Exception {
        refundInFull();
        String payload = "{\"shipmentId\":\"" + UUID.randomUUID() + "\",\"orderId\":\"" + orderId + "\",\"sellerId\":\""
                + SELLER_B + "\",\"cancelledAt\":\"2026-12-07T12:00:00Z\"}";
        var config = Map.<String, Object>of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (var producer = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            for (String value : List.of("not json", payload)) {
                var record = new ProducerRecord<>("balaio.shipments.v1", orderId.toString(), value);
                record.headers().add("message-id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
                record.headers().add("message-type", "shipment.cancelled".getBytes(StandardCharsets.UTF_8));
                producer.send(record).get();
            }
        }
        await().atMost(Duration.ofSeconds(20)).until(() -> available(mug.id()) == 5);
        assertThat(available(coffee.id())).isEqualTo(3);
    }
}
