package dev.balaio.shipping.courier;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.shipping.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/** The courier app's web build calls the API from another origin (the Expo dev server or the e2e build). */
@TestPropertySource(properties = "shipping.courier.cors-allowed-origin-patterns=http://localhost:*")
class CourierCorsTest extends IntegrationTestBase {

    private ResponseEntity<Void> preflight(String origin) {
        return api().method(HttpMethod.OPTIONS).uri("/courier/shipments/available")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .retrieve().toBodilessEntity();
    }

    @Test
    void preflightFromAllowedOriginIsAccepted() {
        var response = preflight("http://localhost:8424");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:8424");
        assertThat(response.getHeaders().getAccessControlAllowHeaders()).map(String::toLowerCase).contains("authorization");
    }

    @Test
    void preflightFromOtherOriginIsRefused() {
        var response = preflight("https://evil.example");

        assertThat(response.getStatusCode().value()).isEqualTo(403);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void actualRequestFromAllowedOriginCarriesTheHeader() {
        String key = courier("Cors Rider");
        var response = api().get().uri("/courier/shipments").header("Origin", "http://localhost:8424")
                .header("Authorization", "Bearer " + key).retrieve().toBodilessEntity();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:8424");
    }

    @Test
    void unauthenticatedErrorStillReadableByTheApp() {
        var response = api().get().uri("/courier/shipments").header("Origin", "http://localhost:8424")
                .retrieve().toBodilessEntity();

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:8424");
    }
}
