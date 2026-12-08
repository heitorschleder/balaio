package dev.balaio.orders.inventory;

/** Who adjusted stock by hand, recorded on the movement. */
public enum StockActor {
    /** A Balaio operator, through {@code /admin/stock}. */
    OPERATOR,
    /** The product's seller, through {@code /seller/stock}. */
    SELLER
}
