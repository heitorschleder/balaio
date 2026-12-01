package dev.balaio.orders.catalog;

import java.util.UUID;

/** The fields of the catalog's public product the orders service needs. Prices in centavos. */
public record CatalogProduct(UUID id, String sku, String title, long priceMinor, String currency, Seller seller,
        Category category) {

    public record Seller(UUID id, String name) {}

    /** @param slug stable key such as {@code cafe}; {@code name} is for people */
    public record Category(String slug, String name) {}
}
