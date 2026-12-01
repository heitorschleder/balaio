package dev.balaio.catalog.product;

/** How many of a seller's products are in each status. */
public record SellerProductSummary(long active, long draft, long archived) {}
