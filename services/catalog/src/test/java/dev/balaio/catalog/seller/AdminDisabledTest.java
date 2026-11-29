package dev.balaio.catalog.seller;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.catalog.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "catalog.admin-token=")
class AdminDisabledTest extends IntegrationTestBase {

    @Test
    void adminApiIsHiddenWithoutAToken() {
        var response = api().post().uri("/admin/sellers").header("Authorization", "Bearer ")
                .contentType(MediaType.APPLICATION_JSON).body("{\"slug\":\"hidden-seller\",\"name\":\"x\"}")
                .retrieve().toBodilessEntity();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidBodiesDoNotRevealTheDisabledApi() {
        var response = api().post().uri("/admin/sellers").header("Authorization", "Bearer x")
                .contentType(MediaType.APPLICATION_JSON).body("{\"slug\":\"X\"}")
                .retrieve().toBodilessEntity();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
