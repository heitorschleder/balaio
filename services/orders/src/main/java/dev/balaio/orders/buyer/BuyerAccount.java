package dev.balaio.orders.buyer;

import java.util.UUID;

/** A buyer account; the email is normalized (trimmed, lower case). */
public record BuyerAccount(UUID id, String email, String name) {}
