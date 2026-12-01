package dev.balaio.shipping.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackingApiTest extends IntegrationTestBase {

    private String code(UUID shipment) {
        return jdbc.sql("SELECT tracking_code FROM shipment WHERE id = :s").param("s", shipment).query(String.class).single();
    }

    @Test
    void publicViewHidesAddress() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");

        var response = api().get().uri("/tracking/{c}", code(shipment)).retrieve().toEntity(JsonNode.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode view = response.getBody();
        assertThat(view.toString()).doesNotContain("Rua das Flores").doesNotContain("Ana Lima").doesNotContain("80010000");
        assertThat(view.get("destination").get("city").asText()).isEqualTo("Curitiba");
        assertThat(view.get("destination").get("state").asText()).isEqualTo("PR");
        assertThat(view.get("status").asText()).isEqualTo("ASSIGNED");
        assertThat(view.get("timeline").findValuesAsText("status")).containsExactly("READY_FOR_PICKUP", "ASSIGNED");
        assertThat(view.get("items").get(0).get("title").asText()).isEqualTo("Café 500 g");
        assertThat(view.has("currentPosition")).isFalse();
    }

    @Test
    void positionHiddenAfterDelivery() {
        String key = courier("Rita Moto");
        UUID shipment = shipment();
        act(key, shipment, "claim");
        act(key, shipment, "pickup");
        act(key, shipment, "positions", Map.of("positions", List.of(PositionTest.point(-25.1, -49.1, Instant.now().minusSeconds(3)))));
        assertThat(api().get().uri("/tracking/{c}", code(shipment)).retrieve().body(JsonNode.class).has("currentPosition")).isTrue();

        act(key, shipment, "deliver");

        assertThat(api().get().uri("/tracking/{c}", code(shipment)).retrieve().body(JsonNode.class).has("currentPosition")).isFalse();
    }

    @Test
    void unknownAndMalformedCodes() {
        assertThat(api().get().uri("/tracking/BL2345678923").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(404);
        assertThat(api().get().uri("/tracking/abc").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void shipmentsByOrder() {
        UUID orderId = UUID.randomUUID();
        shipments(orderId, "Barro Bom (sample)", "Casa Aroma (sample)");

        JsonNode list = api().get().uri("/orders/{o}/shipments", orderId).retrieve().body(JsonNode.class);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("sellerName").asText()).isEqualTo("Barro Bom (sample)");
        assertThat(list.get(0).get("status").asText()).isEqualTo("READY_FOR_PICKUP");
        assertThat(list.get(0).get("trackingCode").asText()).startsWith("BL");
        // The seller dashboard picks the seller's own package by id (M7).
        UUID sellerId = jdbc.sql("SELECT seller_id FROM shipment WHERE order_id = :o AND seller_name = 'Barro Bom (sample)'")
                .param("o", orderId).query(UUID.class).single();
        assertThat(list.get(0).get("sellerId").asText()).isEqualTo(sellerId.toString());
        assertThat(api().get().uri("/orders/{o}/shipments", UUID.randomUUID()).retrieve().body(JsonNode.class)).isEmpty();
    }
}
