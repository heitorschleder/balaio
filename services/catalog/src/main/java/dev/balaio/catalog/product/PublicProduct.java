package dev.balaio.catalog.product;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What shoppers see: no status, version or internal ids beyond the product's own. */
public record PublicProduct(
        UUID id,
        String sku,
        String title,
        String description,
        Category category,
        long priceMinor,
        String currency,
        SellerSummary seller,
        List<ProductImage> images,
        Instant updatedAt) {

    PublicProduct withImages(List<ProductImage> images) {
        return new PublicProduct(id, sku, title, description, category, priceMinor, currency, seller, images, updatedAt);
    }

    public record SellerSummary(UUID id, String slug, String name) {}
}
