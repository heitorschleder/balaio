package dev.balaio.shipping.courier;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.shipping.IntegrationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class AdminCourierTest extends IntegrationTestBase {

    private int mine(String key) {
        var request = api().get().uri("/courier/shipments");
        if (key != null) {
            request = request.header("Authorization", "Bearer " + key);
        }
        return request.retrieve().toBodilessEntity().getStatusCode().value();
    }

    @Test
    void createsCourierAndKeyWorks() {
        var created = api().post().uri("/admin/couriers").header("Authorization", "Bearer " + ADMIN_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("name", "Rita Moto")).retrieve().toEntity(JsonNode.class);

        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String key = created.getBody().get("apiKey").asText();
        assertThat(key).matches("ck_test_[A-Za-z0-9]{32}");
        assertThat(created.getBody().get("keyHint").asText()).isEqualTo(key.substring(key.length() - 4));
        var list = api().get().uri("/courier/shipments").header("Authorization", "Bearer " + key).retrieve().body(JsonNode.class);
        assertThat(list.isArray()).isTrue();
        assertThat(list).isEmpty();
        assertThat(mine(null)).isEqualTo(401);
        assertThat(mine("ck_test_" + "x".repeat(32))).isEqualTo(401);
    }

    @Test
    void adminNeedsTokenAndName() {
        var noToken = api().post().uri("/admin/couriers").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", "Rita")).retrieve().toBodilessEntity();
        assertThat(noToken.getStatusCode().value()).isEqualTo(401);
        var blank = api().post().uri("/admin/couriers").header("Authorization", "Bearer " + ADMIN_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("name", " ")).retrieve().toBodilessEntity();
        assertThat(blank.getStatusCode().value()).isEqualTo(422);
    }
}
