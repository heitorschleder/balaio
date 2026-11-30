package dev.balaio.catalog.seller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestSellers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class SellerApiTest extends IntegrationTestBase {

    private ResponseEntity<JsonNode> createSeller(String auth, String body) {
        var request = api().post().uri("/admin/sellers").contentType(MediaType.APPLICATION_JSON).body(body);
        if (auth != null) {
            request.header("Authorization", auth);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    @Test
    void operatorCreatesSellerWithOneTimeKey() {
        String slug = "casa-" + UUID.randomUUID().toString().substring(0, 8);
        var created = createSeller("Bearer " + ADMIN_TOKEN, "{\"slug\":\"" + slug + "\",\"name\":\"Casa Aroma\"}");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getHeaders().getLocation()).hasToString("/sellers/" + slug);
        assertThat(created.getBody().at("/seller/slug").asText()).isEqualTo(slug);
        assertThat(created.getBody().at("/seller/name").asText()).isEqualTo("Casa Aroma");
        assertThat(created.getBody().get("apiKey").asText()).matches("bk_test_[A-Za-z0-9]{32}");

        var again = createSeller("Bearer " + ADMIN_TOKEN, "{\"slug\":\"" + slug + "\",\"name\":\"Other\"}");
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getBody().get("type").asText()).endsWith("/seller-exists");

        var publicView = api().get().uri("/sellers/" + slug).retrieve().toEntity(JsonNode.class);
        assertThat(publicView.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(publicView.getBody().get("name").asText()).isEqualTo("Casa Aroma");
        assertThat(publicView.getBody().get("activeProducts").asLong()).isZero();
        assertThat(publicView.getBody().has("apiKey")).isFalse();
    }

    @Test
    void invalidSlugIsRejected() {
        var response = createSeller("Bearer " + ADMIN_TOKEN, "{\"slug\":\"X\",\"name\":\"Bad\"}");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("type").asText()).endsWith("/validation");
    }

    @Test
    void adminApiNeedsTheOperatorToken() {
        String body = "{\"slug\":\"no-token-seller\",\"name\":\"x\"}";
        for (String auth : new String[] {null, "Bearer wrong-token", ADMIN_TOKEN}) {
            var response = createSeller(auth, body);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody().get("type").asText()).endsWith("/unauthenticated");
        }
    }

    @Test
    void unknownSellerIsNotFound() {
        var response = api().get().uri("/sellers/does-not-exist").retrieve().toEntity(JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("type").asText()).endsWith("/not-found");
    }

    @Test
    void sellerApiNeedsAValidKey() {
        var seller = TestSellers.create(api());
        String unknownButWellFormed = "Bearer bk_test_" + "A".repeat(32);
        for (String auth : new String[] {null, "Bearer nope", unknownButWellFormed, seller.apiKey()}) {
            var request = api().get().uri("/seller/products");
            if (auth != null) {
                request.header("Authorization", auth);
            }
            var response = request.retrieve().toEntity(JsonNode.class);
            assertThat(response.getStatusCode()).as("auth %s", auth).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getHeaders().getFirst("WWW-Authenticate")).isEqualTo("Bearer");
            assertThat(response.getBody().get("type").asText()).endsWith("/unauthenticated");
        }
        var ok = api().get().uri("/seller/products").header("Authorization", seller.bearer())
                .retrieve().toEntity(JsonNode.class);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void encodedOrParameterizedSellerPathsStillNeedAKey() {
        for (String path : new String[] {"/%73eller/products", "/seller;x=1/products", "/seller/products/"}) {
            var response = api().get().uri(java.net.URI.create("http://localhost:" + port + path))
                    .retrieve().toEntity(JsonNode.class);
            assertThat(response.getStatusCode()).as(path).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void sellerReadsOwnProfile() {
        var seller = TestSellers.create(api());
        var me = api().get().uri("/seller/me").header("Authorization", seller.bearer())
                .retrieve().toEntity(JsonNode.class);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().get("id").asText()).isEqualTo(seller.id().toString());
        assertThat(me.getBody().get("slug").asText()).isEqualTo(seller.slug());
        assertThat(me.getBody().get("name").asText()).isEqualTo("Loja " + seller.slug());
        assertThat(me.getBody().get("activeProducts").asLong()).isZero();

        var anonymous = api().get().uri("/seller/me").retrieve().toEntity(JsonNode.class);
        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(anonymous.getBody().get("type").asText()).endsWith("/unauthenticated");
    }

    @Test
    void adminChecksTheTokenBeforeTheBody() {
        var response = createSeller(null, "{\"slug\":\"X\"}");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst("WWW-Authenticate")).isEqualTo("Bearer");
    }
}
