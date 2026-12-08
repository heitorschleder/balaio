package dev.balaio.orders.seller;

import dev.balaio.orders.catalog.CatalogSeller;
import dev.balaio.orders.inventory.StockAdjustment;
import io.github.heitorschleder.reliability.idempotency.web.IdempotentResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The seller dashboard's stock: the seller's products with their stock, and adjustments. Authenticated by {@link SellerAuthInterceptor}. */
@RestController
class SellerStockController {

    private final SellerStock stock;

    SellerStockController(SellerStock stock) {
        this.stock = stock;
    }

    @GetMapping("/seller/stock")
    SellerStockView.Page list(@RequestAttribute(CurrentSeller.API_KEY) String apiKey,
                              @RequestParam(defaultValue = "1") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return stock.list(apiKey, page, size);
    }

    @GetMapping("/seller/stock/summary")
    SellerStockView.Summary summary(@RequestAttribute(CurrentSeller.API_KEY) String apiKey) {
        return stock.summary(apiKey);
    }

    @GetMapping("/seller/stock/{productId}")
    SellerStockView.Detail detail(@RequestAttribute(CurrentSeller.API_KEY) String apiKey, @PathVariable UUID productId) {
        return stock.detail(apiKey, productId);
    }

    /** Needs an {@code Idempotency-Key}: a retried or double-submitted adjustment applies once. */
    @PostMapping("/seller/stock/{productId}/adjustments")
    ResponseEntity<String> adjust(@RequestAttribute(CurrentSeller.ATTRIBUTE) CatalogSeller seller,
                                  @RequestAttribute(CurrentSeller.API_KEY) String apiKey,
                                  @PathVariable UUID productId,
                                  @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody StockAdjustment request) {
        return IdempotentResponses.toResponseEntity(stock.adjust(seller.id(), apiKey, productId, key, request));
    }
}
