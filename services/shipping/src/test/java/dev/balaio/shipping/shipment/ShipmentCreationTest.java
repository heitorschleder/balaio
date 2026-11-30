package dev.balaio.shipping.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.balaio.shipping.IntegrationTestBase;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShipmentCreationTest extends IntegrationTestBase {

    @Test
    void onePackagePerSeller() {
        UUID orderId = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", orderId.toString(),
                orderConfirmed(orderId, "Barro Bom (sample)", "Casa Aroma (sample)"));

        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(orderId).size() == 2);
        assertThat(shipmentStatuses(orderId)).containsOnly("READY_FOR_PICKUP");
        var codes = jdbc.sql("SELECT tracking_code FROM shipment WHERE order_id = :o").param("o", orderId)
                .query(String.class).list();
        assertThat(codes).doesNotHaveDuplicates().allMatch(TrackingCodes::looksValid);
        var items = jdbc.sql("SELECT items->0->>'title' FROM shipment WHERE order_id = :o LIMIT 1").param("o", orderId)
                .query(String.class).single();
        assertThat(items).isEqualTo("Café 500 g");
    }

    @Test
    void duplicateDeliveryCreatesOnce() {
        UUID orderId = UUID.randomUUID();
        String payload = orderConfirmed(orderId, "Barro Bom (sample)", "Casa Aroma (sample)");
        String messageId = UUID.randomUUID().toString();
        publish(messageId, "order.confirmed", orderId.toString(), payload);
        publish(messageId, "order.confirmed", orderId.toString(), payload);
        publish(UUID.randomUUID().toString(), "order.confirmed", orderId.toString(), payload);
        // A marker after the duplicates: once it is processed, the duplicates were too.
        UUID marker = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", marker.toString(), orderConfirmed(marker, "Casa Aroma (sample)"));

        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(marker).size() == 1);
        assertThat(shipmentStatuses(orderId)).hasSize(2);
        var events = jdbc.sql("""
                        SELECT count(*) FROM shipment_event e JOIN shipment s ON s.id = e.shipment_id WHERE s.order_id = :o
                        """)
                .param("o", orderId).query(Integer.class).single();
        assertThat(events).isEqualTo(2);
    }

    @Test
    void malformedEventIsSkipped() {
        UUID broken = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", broken.toString(),
                orderConfirmed(broken, "Casa Aroma (sample)").replace("\"shippingAddress\":{", "\"shippingAddress\":null,\"x\":{"));
        publish(UUID.randomUUID().toString(), "order.confirmed", broken.toString(), "not json");
        publish(UUID.randomUUID().toString(), "order.confirmed", broken.toString(),
                orderConfirmed(broken, "Casa Aroma (sample)").replaceAll("\"packages\":\\[.*\\]", "\"packages\":[null]"));
        publish(UUID.randomUUID().toString(), "order.confirmed", broken.toString(), null);
        UUID valid = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", valid.toString(), orderConfirmed(valid, "Casa Aroma (sample)"));

        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(valid).size() == 1);
        assertThat(shipmentStatuses(broken)).isEmpty();
    }

    @Test
    void otherTypesAreIgnored() {
        UUID orderId = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.cancelled", orderId.toString(), orderConfirmed(orderId, "Casa Aroma (sample)"));
        UUID marker = UUID.randomUUID();
        publish(UUID.randomUUID().toString(), "order.confirmed", marker.toString(), orderConfirmed(marker, "Casa Aroma (sample)"));

        await().atMost(Duration.ofSeconds(15)).until(() -> shipmentStatuses(marker).size() == 1);
        assertThat(shipmentStatuses(orderId)).isEmpty();
    }
}
