package dev.balaio.orders.inventory;

/** Units of one product that can be sold, that unpaid orders hold, and that are sold. */
public record StockLevels(int available, int reserved, int sold) {}
