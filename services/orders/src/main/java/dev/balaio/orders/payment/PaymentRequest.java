package dev.balaio.orders.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /orders/{id}/payments}. Card data is passed to vintem and never stored. */
public record PaymentRequest(@NotNull @Pattern(regexp = "CARD|PIX", message = "must be CARD or PIX") String method,
        @Valid Card card) {

    @AssertTrue(message = "requires card for CARD and no card for PIX")
    public boolean isMethodConsistent() {
        return method == null || method.equals("CARD") == (card != null);
    }

    public record Card(
            @NotBlank @Size(max = 19) String number,
            @NotNull @Min(1) @Max(12) Integer expMonth,
            @NotNull @Min(2000) @Max(2100) Integer expYear,
            @NotBlank @Size(max = 4) String cvc,
            @NotBlank @Size(max = 100) String holderName) {

        @Override
        public String toString() {
            return "Card[last4=" + (number == null ? "" : number.substring(Math.max(0, number.length() - 4))) + "]";
        }
    }
}
