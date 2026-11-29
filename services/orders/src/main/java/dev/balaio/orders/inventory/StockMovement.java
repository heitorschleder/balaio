package dev.balaio.orders.inventory;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/** One line of the stock ledger. {@code delta} is the change to available units. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StockMovement(long id, String kind, int delta, int availableAfter, UUID orderId, String reason,
        Instant createdAt) {}
