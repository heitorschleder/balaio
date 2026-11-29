package dev.balaio.catalog.search;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.UUID;

/**
 * A product as stored in the search index. {@code version} is the product's version and becomes the
 * document's external version, so it is sent as index metadata rather than in the source.
 */
public record ProductDocument(
        UUID id,
        @JsonIgnore long version,
        String title,
        String description,
        String categorySlug,
        String categoryName,
        UUID sellerId,
        String sellerSlug,
        String sellerName,
        long priceMinor,
        String currency,
        String status,
        Instant createdAt) {}
