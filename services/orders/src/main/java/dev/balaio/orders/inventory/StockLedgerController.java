package dev.balaio.orders.inventory;

import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.error.OrdersException;
import io.github.heitorschleder.reliability.idempotency.Idempotency;
import io.github.heitorschleder.reliability.idempotency.IdempotentResult;
import io.github.heitorschleder.reliability.idempotency.web.IdempotentResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Operator API for the stock ledger: read a product's stock and adjust it by a number of units (ADR 0007). */
@RestController
class StockLedgerController {

    /** @param delta units received (positive) or written off (negative); never zero */
    record AdjustmentRequest(@NotNull @Min(-100_000) @Max(100_000) Integer delta,
            @NotBlank @Size(max = 200) String reason) {}

    private final StockRepository stock;
    private final CatalogClient catalog;
    private final Idempotency idempotency;

    StockLedgerController(StockRepository stock, CatalogClient catalog, Idempotency idempotency) {
        this.stock = stock;
        this.catalog = catalog;
        this.idempotency = idempotency;
    }

    @GetMapping("/admin/stock/{productId}")
    StockView get(@PathVariable UUID productId) {
        return stock.view(productId)
                .orElseThrow(() -> OrdersException.notFound("product " + productId + " has no stock record"));
    }

    /**
     * Adds or writes off units. The {@code Idempotency-Key} makes a retried request apply once; a write-off
     * larger than the available units is refused and leaves the key unused.
     */
    @PostMapping("/admin/stock/{productId}/adjustments")
    ResponseEntity<String> adjust(@PathVariable UUID productId,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody AdjustmentRequest request) {
        if (request.delta() == 0) {
            throw OrdersException.validation("delta must not be 0");
        }
        catalog.get(productId).orElseThrow(() -> OrdersException.unknownProduct(productId));
        String fingerprint = idempotency.fingerprint("POST /admin/stock/" + productId + "/adjustments", request);
        var response = idempotency.execute("admin-stock", key, fingerprint, () -> {
            if (stock.adjust(productId, request.delta(), request.reason().strip(), StockActor.OPERATOR).isEmpty()) {
                throw OrdersException.insufficientStock(stock.available(productId));
            }
            return new IdempotentResult(201, stock.view(productId).orElseThrow());
        });
        return IdempotentResponses.toResponseEntity(response);
    }
}
