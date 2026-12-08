package dev.balaio.orders.buyer;

import static dev.balaio.orders.buyer.Buyers.PASSWORD;
import static dev.balaio.orders.buyer.Buyers.newEmail;
import static dev.balaio.orders.buyer.Buyers.signIn;
import static dev.balaio.orders.buyer.Buyers.signUp;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import org.junit.jupiter.api.Test;

/** Five failed sign-ins in a row lock the email for 15 minutes, whether or not an account has it. */
class BuyerSignInThrottleTest extends IntegrationTestBase {

    private void fail(String email, int times) {
        for (int i = 0; i < times; i++) {
            assertThat(signIn(api(), email, "wrong password!").getStatusCode().value()).isEqualTo(401);
        }
    }

    @Test
    void fifthFailureLocksTheEmail() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);
        fail(email, 5);

        var locked = signIn(api(), email, PASSWORD);

        assertThat(locked.getStatusCode().value()).isEqualTo(429);
        assertThat(locked.getBody().get("type").asText()).endsWith("/too-many-attempts");
        int retryAfter = Integer.parseInt(locked.getHeaders().getFirst("Retry-After"));
        assertThat(retryAfter).isBetween(1, 900);
    }

    @Test
    void unknownEmailLocksToo() {
        String email = newEmail();
        fail(email, 5);

        assertThat(signIn(api(), email, PASSWORD).getStatusCode().value()).isEqualTo(429);
    }

    @Test
    void lockIsPerNormalizedEmail() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);
        fail(email.toUpperCase(), 5);

        assertThat(signIn(api(), email, PASSWORD).getStatusCode().value()).isEqualTo(429);
    }

    @Test
    void successResetsFailures() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);
        fail(email, 4);
        assertThat(signIn(api(), email, PASSWORD).getStatusCode().value()).isEqualTo(201);

        fail(email, 4);

        assertThat(signIn(api(), email, PASSWORD).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void lockLiftsAfterLockout() {
        String email = newEmail();
        signUp(api(), "Ana", email, PASSWORD);
        fail(email, 5);
        jdbc.sql("UPDATE buyer_sign_in_throttle SET locked_until = now() - interval '1 second' WHERE email_hash = :h")
                .param("h", BuyerTokens.hash(email)).update();

        assertThat(signIn(api(), email, PASSWORD).getStatusCode().value()).isEqualTo(201);
    }
}
