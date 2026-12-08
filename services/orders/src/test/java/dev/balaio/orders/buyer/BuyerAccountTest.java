package dev.balaio.orders.buyer;

import static dev.balaio.orders.buyer.Buyers.PASSWORD;
import static dev.balaio.orders.buyer.Buyers.me;
import static dev.balaio.orders.buyer.Buyers.newEmail;
import static dev.balaio.orders.buyer.Buyers.signIn;
import static dev.balaio.orders.buyer.Buyers.signUp;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class BuyerAccountTest extends IntegrationTestBase {

    private static void assert401(ResponseEntity<JsonNode> response, String slug) {
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getBody().get("type").asText()).endsWith("/" + slug);
    }

    @Test
    void signUpSignsIn() {
        String email = newEmail();

        var response = signUp(api(), "Ana Souza", email, PASSWORD);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode body = response.getBody();
        assertThat(body.get("token").asText()).startsWith("bs_");
        assertThat(body.get("supportPass").asText()).startsWith("sp_");
        assertThat(body.get("expiresAt").asText()).isNotBlank();
        assertThat(body.get("buyer").get("email").asText()).isEqualTo(email);
        var profile = me(api(), body.get("token").asText());
        assertThat(profile.getStatusCode().value()).isEqualTo(200);
        assertThat(profile.getBody().get("name").asText()).isEqualTo("Ana Souza");
        assertThat(profile.getBody().get("email").asText()).isEqualTo(email);
        assertThat(profile.getBody().has("passwordHash")).isFalse();
    }

    @Test
    void emailIsNormalized() {
        String email = newEmail();
        signUp(api(), "Ana", "  " + email.toUpperCase() + " ", PASSWORD);

        var response = signIn(api(), email, PASSWORD);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody().get("buyer").get("email").asText()).isEqualTo(email);
    }

    @Test
    void duplicateEmailIs409EmailTaken() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);

        var response = signUp(api(), "Other", email.toUpperCase(), "another long password");

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("type").asText()).endsWith("/email-taken");
    }

    @Test
    void shortPasswordIsRefused() {
        var response = signUp(api(), "Ana", newEmail(), "short");

        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody().get("detail").asText()).contains("password");
    }

    @Test
    void passwordOverBcryptsSeventyTwoBytesIsRefusedNot500() {
        var ascii = signUp(api(), "Ana", newEmail(), "x".repeat(73));
        var multibyte = signUp(api(), "Ana", newEmail(), "é".repeat(40)); // 80 bytes in UTF-8

        for (var response : java.util.List.of(ascii, multibyte)) {
            assertThat(response.getStatusCode().value()).isEqualTo(422);
            assertThat(response.getBody().get("detail").asText()).contains("72 bytes");
        }
        assertThat(signUp(api(), "Ana", newEmail(), "x".repeat(72)).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void wrongPasswordAndUnknownEmailAreTheSame401() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);

        var wrong = signIn(api(), email, "not the password");
        var unknown = signIn(api(), newEmail(), PASSWORD);

        assert401(wrong, "invalid-credentials");
        assert401(unknown, "invalid-credentials");
        assertThat(wrong.getBody().get("detail")).isEqualTo(unknown.getBody().get("detail"));
    }

    @Test
    void signOutEndsTheSession() {
        String token = Buyers.newBuyer(api()).get("token").asText();

        var out = api().delete().uri("/buyers/sessions/current").header("Authorization", "Bearer " + token)
                .retrieve().toBodilessEntity();

        assertThat(out.getStatusCode().value()).isEqualTo(204);
        assert401(me(api(), token), "unauthenticated");
    }

    @Test
    void expiredSessionIs401() {
        String token = Buyers.newBuyer(api()).get("token").asText();
        jdbc.sql("UPDATE buyer_session SET expires_at = now() - interval '1 second' WHERE token_hash = :h")
                .param("h", BuyerTokens.hash(token)).update();

        assert401(me(api(), token), "unauthenticated");
    }

    @Test
    void missingOrMalformedTokenIs401() {
        assert401(me(api(), null), "unauthenticated");
        assert401(me(api(), "nope"), "unauthenticated");
        assert401(me(api(), "sp_" + "a".repeat(43)), "unauthenticated");
    }

    @Test
    void passwordHashIsBcrypt() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);

        String hash = jdbc.sql("SELECT password_hash FROM buyer_account WHERE email = :e").param("e", email)
                .query(String.class).single();

        assertThat(hash).startsWith("$2");
    }
}
