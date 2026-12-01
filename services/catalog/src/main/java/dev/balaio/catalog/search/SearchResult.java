package dev.balaio.catalog.search;

import dev.balaio.catalog.product.Category;
import dev.balaio.catalog.product.ProductImage;
import java.util.List;
import java.util.UUID;

public record SearchResult(List<Item> items, long total, int page, int size, Facets facets) {

    /** {@code image} is the product's main photo, or null when it has none. */
    public record Item(UUID id, String title, long priceMinor, String currency, Category category, Seller seller,
                       ProductImage image) {

        Item withImage(ProductImage image) {
            return new Item(id, title, priceMinor, currency, category, seller, image);
        }
    }

    public record Seller(UUID id, String slug, String name) {}

    public record Facets(List<FacetValue> categories, List<FacetValue> sellers) {}

    public record FacetValue(String slug, String name, long count) {}
}
