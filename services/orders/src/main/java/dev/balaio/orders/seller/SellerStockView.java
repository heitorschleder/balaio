package dev.balaio.orders.seller;

import dev.balaio.orders.inventory.StockMovement;
import java.util.List;
import java.util.UUID;

/**
 * Stock as the seller dashboard shows it. {@code onHand} is what the seller holds: units on sale plus units
 * held by unpaid orders ({@code available + reserved}). Sold units have left the stock.
 */
public final class SellerStockView {

    private SellerStockView() {}

    /** @param status the catalog's product status: ACTIVE, DRAFT or ARCHIVED */
    public record Item(UUID productId, String sku, String title, String status, int onHand, int reserved, int available,
            int sold) {}

    public record Page(List<Item> items, int page, int size) {}

    /** @param outOfStock ACTIVE products with no unit available: shoppers cannot buy them */
    public record Summary(int products, int outOfStock, int unitsAvailable, int unitsReserved) {}

    /** One product with its latest ledger lines, newest first. */
    public record Detail(UUID productId, String sku, String title, String status, int onHand, int reserved,
            int available, int sold, List<StockMovement> movements) {}
}
