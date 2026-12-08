package dev.balaio.orders.inventory;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A change to a product's stock by hand, from an operator or the product's seller.
 *
 * @param delta units received (positive) or written off (negative); never zero
 * @param reason why, shown in the stock ledger
 */
public record StockAdjustment(@NotNull @Min(-100_000) @Max(100_000) Integer delta,
        @NotBlank @Size(max = 200) String reason) {}
