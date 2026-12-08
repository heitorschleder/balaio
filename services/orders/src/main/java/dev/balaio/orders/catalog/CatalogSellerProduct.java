package dev.balaio.orders.catalog;

import java.util.UUID;

/**
 * The fields of the catalog's seller API product ({@code GET /seller/products}) the orders service needs.
 *
 * @param status ACTIVE, DRAFT or ARCHIVED
 */
public record CatalogSellerProduct(UUID id, String sku, String title, String status) {}
