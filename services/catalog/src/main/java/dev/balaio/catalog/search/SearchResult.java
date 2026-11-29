package dev.balaio.catalog.search;

import dev.balaio.catalog.product.Category;
import java.util.List;
import java.util.UUID;

public record SearchResult(List<Item> items, long total, int page, int size, Facets facets) {

    public record Item(UUID id, String title, long priceMinor, String currency, Category category, Seller seller) {}

    public record Seller(UUID id, String slug, String name) {}

    public record Facets(List<FacetValue> categories, List<FacetValue> sellers) {}

    public record FacetValue(String slug, String name, long count) {}
}
