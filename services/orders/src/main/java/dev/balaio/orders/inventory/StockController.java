package dev.balaio.orders.inventory;

import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.error.OrdersException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator API to set how many units of a product can be sold, outright (first load or a recount).
 * Day-to-day changes go through {@link StockLedgerController}'s adjustments, which cannot overwrite
 * units taken by checkouts in the meantime.
 */
@RestController
class StockController {

    record StockRequest(@NotNull @Min(0) Integer available) {}

    record StockLevel(UUID productId, int available) {}

    private final StockRepository stock;
    private final CatalogClient catalog;
    private final TransactionTemplate tx;

    StockController(StockRepository stock, CatalogClient catalog, TransactionTemplate tx) {
        this.stock = stock;
        this.catalog = catalog;
        this.tx = tx;
    }

    @PutMapping("/admin/stock/{productId}")
    StockLevel set(@PathVariable UUID productId, @Valid @RequestBody StockRequest request) {
        catalog.get(productId).orElseThrow(() -> OrdersException.unknownProduct(productId));
        return new StockLevel(productId, tx.execute(status -> stock.set(productId, request.available())));
    }
}
