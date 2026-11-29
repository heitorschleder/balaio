package dev.balaio.orders.inventory;

import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.error.OrdersException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Operator API to set how many units of a product can be sold. Sellers get their own in a later item. */
@RestController
class StockController {

    record StockRequest(@NotNull @Min(0) Integer available) {}

    record StockLevel(UUID productId, int available) {}

    private final StockRepository stock;
    private final CatalogClient catalog;

    StockController(StockRepository stock, CatalogClient catalog) {
        this.stock = stock;
        this.catalog = catalog;
    }

    @PutMapping("/admin/stock/{productId}")
    StockLevel set(@PathVariable UUID productId, @Valid @RequestBody StockRequest request) {
        catalog.get(productId).orElseThrow(() -> OrdersException.unknownProduct(productId));
        return new StockLevel(productId, stock.set(productId, request.available()));
    }
}
