package dev.balaio.orders.payment;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.OrderView;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PaymentController {

    private static final int MAX_KEY_LENGTH = 100;

    private final PaymentService payments;

    PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    /**
     * 200 when the order is paid, 202 while the payment is pending (a Pix charge, or a capture still
     * being retried), 402 when the card is declined. Retry with the same Idempotency-Key after a 503 or a
     * lost response; use a new key to pay with another card.
     */
    @PostMapping("/orders/{id}/payments")
    ResponseEntity<OrderView> pay(@PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody PaymentRequest request) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw OrdersException.badRequest("Idempotency-Key must have 1 to " + MAX_KEY_LENGTH + " characters");
        }
        var result = payments.pay(id, key, request);
        return ResponseEntity.status(result.httpStatus()).body(result.order());
    }
}
