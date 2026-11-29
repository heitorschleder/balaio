package dev.balaio.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

/** Creates sellers through the admin API so every test owns its data. */
public final class TestSellers {

    public record Created(UUID id, String slug, String apiKey) {
        public String bearer() {
            return "Bearer " + apiKey;
        }
    }

    private TestSellers() {}

    public static Created create(RestClient api) {
        String slug = "seller-" + UUID.randomUUID().toString().substring(0, 8);
        var response = api.post().uri("/admin/sellers")
                .header("Authorization", "Bearer " + IntegrationTestBase.ADMIN_TOKEN)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("{\"slug\":\"" + slug + "\",\"name\":\"Loja " + slug + "\"}")
                .retrieve().toEntity(JsonNode.class);
        if (response.getStatusCode() != HttpStatus.CREATED) {
            throw new IllegalStateException("seller not created: " + response);
        }
        JsonNode body = response.getBody();
        return new Created(UUID.fromString(body.at("/seller/id").asText()), slug, body.get("apiKey").asText());
    }
}
