package dev.balaio.catalog.product;

import java.time.Instant;
import java.util.UUID;

/** A seller's product as the seller API shows it. {@code version} is the ETag. */
public record Product(
        UUID id,
        UUID sellerId,
        String sku,
        String title,
        String description,
        String categorySlug,
        long priceMinor,
        String currency,
        ProductStatus status,
        long version,
        Instant createdAt,
        Instant updatedAt) {}
