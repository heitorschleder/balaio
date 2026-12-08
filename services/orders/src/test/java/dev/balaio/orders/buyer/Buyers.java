package dev.balaio.orders.buyer;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Helpers for tests that need a signed-in buyer. */
final class Buyers {

    static final String PASSWORD = "correct horse battery";

    private Buyers() {}

    static String newEmail() {
        return "buyer-" + UUID.randomUUID() + "@example.com";
    }

    static ResponseEntity<JsonNode> signUp(RestClient api, String name, String email, String password) {
        return api.post().uri("/buyers").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", name, "email", email, "password", password))
                .retrieve().toEntity(JsonNode.class);
    }

    static ResponseEntity<JsonNode> signIn(RestClient api, String email, String password) {
        return api.post().uri("/buyers/sessions").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("email", email, "password", password))
                .retrieve().toEntity(JsonNode.class);
    }

    static ResponseEntity<JsonNode> me(RestClient api, String token) {
        var request = api.get().uri("/buyers/me");
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    /** A new account; returns the sign-up response body (token, supportPass, expiresAt, buyer). */
    static JsonNode newBuyer(RestClient api) {
        return signUp(api, "Ana Souza", newEmail(), PASSWORD).getBody();
    }
}
