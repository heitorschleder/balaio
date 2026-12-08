package dev.balaio.orders.order;

import dev.balaio.orders.buyer.BuyerAccount;
import dev.balaio.orders.buyer.BuyerService;
import dev.balaio.orders.error.OrdersException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrderController {

    /** @param taxId the buyer's CPF, formatted or digits only; optional so clients from before M11 keep working */
    record BuyerRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Email @Size(max = 254) String email,
            String taxId) {

        /** The CPF as 11 digits, null when none was given (blank counts as none). */
        String normalizedTaxId() {
            if (taxId == null || taxId.isBlank()) {
                return null;
            }
            return Cpf.normalize(taxId).orElseThrow(() -> OrdersException.validation(
                    "buyer.taxId must be a CPF such as 529.982.247-25: 11 digits whose check digits match"));
        }
    }

    /** The 27 federative units. */
    private static final String UF = "(?i)AC|AL|AP|AM|BA|CE|DF|ES|GO|MA|MT|MS|MG|PA|PB|PR|PE|PI|RJ|RN|RS|RO|RR|SC|SP|SE|TO";

    record ShippingAddressRequest(
            @Size(max = 120) String recipient,
            @NotBlank @Size(max = 160) String street,
            @NotBlank @Size(max = 20) String number,
            @Size(max = 80) String complement,
            @NotBlank @Size(max = 80) String district,
            @NotBlank @Size(max = 80) String city,
            @NotNull @Pattern(regexp = UF, message = "must be a Brazilian state code such as SP or PR") String state,
            @NotNull @Pattern(regexp = "\\d{5}-?\\d{3}", message = "must be a CEP such as 80010-000") String postalCode) {

        ShippingAddress normalize(String buyerName) {
            return new ShippingAddress(blankToNull(recipient) == null ? buyerName : recipient.strip(), street.strip(),
                    number.strip(), blankToNull(complement), district.strip(), city.strip(),
                    state.toUpperCase(java.util.Locale.ROOT), postalCode.replace("-", ""));
        }

        private static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }
    }

    record CheckoutRequest(@NotNull @Valid BuyerRequest buyer, @NotNull @Valid ShippingAddressRequest shippingAddress) {}

    private final CheckoutService checkout;
    private final OrderViews views;
    private final BuyerService buyers;

    public OrderController(CheckoutService checkout, OrderViews views, BuyerService buyers) {
        this.checkout = checkout;
        this.views = views;
        this.buyers = buyers;
    }

    /** 201 with a new order, or 200 with the order this cart already became (a repeated click). */
    @PostMapping("/carts/{id}/checkout")
    ResponseEntity<OrderView> checkout(@PathVariable UUID id, @Valid @RequestBody CheckoutRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        String buyerName = request.buyer().name().strip();
        String email = request.buyer().email().strip();
        UUID accountId = null;
        if (authorization != null) {
            // A buyer who sent a session must not silently become a guest when it has ended (ADR 0019).
            BuyerAccount account = BuyerService.bearer(authorization)
                    .flatMap(buyers::resolve)
                    .flatMap(current -> buyers.account(current.buyerId()))
                    .orElseThrow(() -> OrdersException.unauthenticated("sign in again: the buyer session is missing or ended"));
            accountId = account.id();
            email = account.email();
        }
        var buyer = new CheckoutService.Buyer(buyerName, email, request.buyer().normalizedTaxId(), accountId);
        var result = checkout.checkout(id, buyer, request.shippingAddress().normalize(buyerName));
        OrderView order = views.get(result.orderId());
        return result.created()
                ? ResponseEntity.created(URI.create("/orders/" + order.id())).body(order)
                : ResponseEntity.ok(order);
    }

    @GetMapping("/orders/{id}")
    OrderView get(@PathVariable UUID id) {
        return views.get(id);
    }
}
