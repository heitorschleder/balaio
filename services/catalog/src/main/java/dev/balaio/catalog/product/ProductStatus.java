package dev.balaio.catalog.product;

/** Only {@code ACTIVE} products are public (product page and search). Products are never deleted. */
public enum ProductStatus {
    DRAFT,
    ACTIVE,
    ARCHIVED
}
