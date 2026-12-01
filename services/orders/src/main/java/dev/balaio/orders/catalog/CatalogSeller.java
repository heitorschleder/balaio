package dev.balaio.orders.catalog;

import java.util.UUID;

/** The fields of the catalog's {@code GET /seller/me} the orders service needs. */
public record CatalogSeller(UUID id, String slug, String name) {}
