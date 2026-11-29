package dev.balaio.orders.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrderController {

    record BuyerRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Email @Size(max = 254) String email) {}

    record CheckoutRequest(@NotNull @Valid BuyerRequest buyer) {}

    private final CheckoutService checkout;
    private final OrderViews views;

    public OrderController(CheckoutService checkout, OrderViews views) {
        this.checkout = checkout;
        this.views = views;
    }

    /** 201 with a new order, or 200 with the order this cart already became (a repeated click). */
    @PostMapping("/carts/{id}/checkout")
    ResponseEntity<OrderView> checkout(@PathVariable UUID id, @Valid @RequestBody CheckoutRequest request) {
        var result = checkout.checkout(id, new CheckoutService.Buyer(request.buyer().name().strip(),
                request.buyer().email().strip()));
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
