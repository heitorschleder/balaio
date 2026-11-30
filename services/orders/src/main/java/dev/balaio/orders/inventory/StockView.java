package dev.balaio.orders.inventory;

import java.util.List;
import java.util.UUID;

/**
 * Stock of one product: units that can be sold, units held by unpaid orders, units sold, and the
 * latest ledger lines, newest first.
 */
public record StockView(UUID productId, int available, int reserved, int sold, List<StockMovement> movements) {}
