package dev.balaio.orders.buyer;

import dev.balaio.orders.error.OrdersException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Buyer accounts: sign-up, sign-in, sign-out and the profile (ADR 0019). */
@RestController
class BuyerController {

    record SignUpRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Email @Size(max = 254) String email,
            @NotNull @Size(min = 10, max = 128, message = "must be 10 to 128 characters") String password) {

        SignUpRequest {
            email = email == null ? null : email.strip();
        }
    }

    record SignInRequest(@NotBlank @Size(max = 254) String email, @NotNull @Size(max = 128) String password) {}

    /** @param checkoutDefaults null until the buyer's first order */
    record BuyerProfile(UUID id, String name, String email, BuyerOrders.CheckoutDefaults checkoutDefaults) {}

    record SessionView(String token, String supportPass, Instant expiresAt, BuyerProfile buyer) {}

    static final int MAX_ORDERS_PAGE = 50;

    private final BuyerService buyers;
    private final BuyerOrders orders;

    BuyerController(BuyerService buyers, BuyerOrders orders) {
        this.buyers = buyers;
        this.orders = orders;
    }

    /** BCrypt reads at most 72 bytes; a longer password would be refused by the encoder (or cut, on sign-in). */
    static final int MAX_PASSWORD_BYTES = 72;

    @PostMapping("/buyers")
    ResponseEntity<SessionView> signUp(@Valid @RequestBody SignUpRequest request) {
        if (request.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw OrdersException.validation("password must be at most " + MAX_PASSWORD_BYTES
                    + " bytes in UTF-8 (72 letters without accents, fewer with accents)");
        }
        return created(buyers.signUp(request.name(), request.email(), request.password()));
    }

    @PostMapping("/buyers/sessions")
    ResponseEntity<SessionView> signIn(@Valid @RequestBody SignInRequest request) {
        return created(buyers.signIn(request.email(), request.password()));
    }

    @DeleteMapping("/buyers/sessions/current")
    ResponseEntity<Void> signOut(@RequestAttribute(CurrentBuyer.ATTRIBUTE) CurrentBuyer buyer) {
        buyers.signOut(buyer.sessionId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/buyers/me")
    BuyerProfile me(@RequestAttribute(CurrentBuyer.ATTRIBUTE) CurrentBuyer buyer) {
        var account = buyers.account(buyer.buyerId())
                .orElseThrow(() -> OrdersException.unauthenticated("sign in again: the account no longer exists"));
        return new BuyerProfile(account.id(), account.name(), account.email(),
                orders.checkoutDefaults(account.id()).orElse(null));
    }

    /** The buyer's orders, newest first. */
    @GetMapping("/buyers/me/orders")
    List<BuyerOrders.Summary> myOrders(@RequestAttribute(CurrentBuyer.ATTRIBUTE) CurrentBuyer buyer,
            @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_ORDERS_PAGE) {
            throw OrdersException.badRequest("limit must be between 1 and " + MAX_ORDERS_PAGE);
        }
        return orders.list(buyer.buyerId(), limit);
    }

    /** Right after sign-up or sign-in: the checkout defaults are not looked up. */
    private static BuyerProfile profile(BuyerAccount account) {
        return new BuyerProfile(account.id(), account.name(), account.email(), null);
    }

    private static ResponseEntity<SessionView> created(BuyerService.Session session) {
        return ResponseEntity.created(URI.create("/buyers/me"))
                .body(new SessionView(session.token(), session.supportPass(), session.expiresAt(),
                        profile(session.account())));
    }
}
