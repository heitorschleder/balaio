package dev.balaio.catalog.product;

/** A product photo: a path the catalog serves under {@code /media/}, and its text alternative. */
public record ProductImage(String url, String alt) {}
