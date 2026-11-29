package dev.balaio.catalog.seller;

import java.time.Instant;
import java.util.UUID;

public record Seller(UUID id, String slug, String name, Instant createdAt) {}
