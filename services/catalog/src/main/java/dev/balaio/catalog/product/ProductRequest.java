package dev.balaio.catalog.product;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of create and update. On update the SKU is immutable (omit it or send the same one) and an
 * omitted {@code status} keeps the current one; on create it defaults to {@code DRAFT}.
 */
public record ProductRequest(
        @Pattern(regexp = "^[A-Za-z0-9._-]{1,64}$", message = "must be 1 to 64 letters, digits, dots, dashes or underscores")
        String sku,
        @NotBlank @Size(min = 3, max = 120) String title,
        @Size(max = 5000) String description,
        @NotBlank String categorySlug,
        @NotNull @Min(1) @Max(1_000_000_000) Long priceMinor,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be an ISO 4217 code such as BRL") String currency,
        ProductStatus status) {

    String descriptionOrEmpty() {
        return description == null ? "" : description;
    }
}
