package dev.balaio.orders.seller;

import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.catalog.CatalogSellerProduct;
import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.inventory.StockActor;
import dev.balaio.orders.inventory.StockAdjustment;
import dev.balaio.orders.inventory.StockLevels;
import dev.balaio.orders.inventory.StockRepository;
import dev.balaio.orders.inventory.StockView;
import io.github.heitorschleder.reliability.idempotency.Idempotency;
import io.github.heitorschleder.reliability.idempotency.IdempotentResponse;
import io.github.heitorschleder.reliability.idempotency.IdempotentResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The seller's view of stock. Which products are the seller's is the catalog's to say: every call asks the
 * catalog's seller API with the seller's own key, so drafts and archived products count and another seller's
 * product is simply not found (ADR 0018). Stock itself stays in orders (ADR 0007).
 */
@Component
class SellerStock {

    static final int MAX_PAGE_SIZE = 100;
    /** The summary reads the catalog in pages of 100, at most this many: 2 000 products. */
    static final int SUMMARY_MAX_PAGES = 20;

    private static final StockLevels NONE = new StockLevels(0, 0, 0);

    private final CatalogClient catalog;
    private final StockRepository stock;
    private final Idempotency idempotency;

    SellerStock(CatalogClient catalog, StockRepository stock, Idempotency idempotency) {
        this.catalog = catalog;
        this.stock = stock;
        this.idempotency = idempotency;
    }

    /** The seller's products in the catalog's order, with their stock. */
    SellerStockView.Page list(String apiKey, int page, int size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw OrdersException.validation("page must be at least 1 and size between 1 and " + MAX_PAGE_SIZE);
        }
        List<CatalogSellerProduct> products = catalog.sellerProducts(apiKey, page, size);
        Map<UUID, StockLevels> levels = stock.levels(products.stream().map(CatalogSellerProduct::id).toList());
        var items = products.stream().map(p -> item(p, levels.getOrDefault(p.id(), NONE))).toList();
        return new SellerStockView.Page(items, page, size);
    }

    SellerStockView.Summary summary(String apiKey) {
        var all = new ArrayList<SellerStockView.Item>();
        for (int page = 1; page <= SUMMARY_MAX_PAGES; page++) {
            var items = list(apiKey, page, MAX_PAGE_SIZE).items();
            all.addAll(items);
            if (items.size() < MAX_PAGE_SIZE) {
                break;
            }
        }
        int outOfStock = (int) all.stream().filter(i -> "ACTIVE".equals(i.status()) && i.available() == 0).count();
        return new SellerStockView.Summary(all.size(), outOfStock,
                all.stream().mapToInt(SellerStockView.Item::available).sum(),
                all.stream().mapToInt(SellerStockView.Item::reserved).sum());
    }

    /** @throws OrdersException not-found when the product is not the seller's */
    SellerStockView.Detail detail(String apiKey, UUID productId) {
        return detail(own(apiKey, productId));
    }

    /**
     * Receives or writes off units of the seller's own product. The key is scoped to the seller, so two sellers
     * may pick the same key. A write-off larger than the available units is refused and leaves the key unused.
     */
    IdempotentResponse adjust(UUID sellerId, String apiKey, UUID productId, String key, StockAdjustment request) {
        if (request.delta() == 0) {
            throw OrdersException.validation("delta must not be 0");
        }
        CatalogSellerProduct product = own(apiKey, productId);
        String fingerprint = idempotency.fingerprint("POST /seller/stock/" + productId + "/adjustments", request);
        return idempotency.execute("seller-stock:" + sellerId, key, fingerprint, () -> {
            if (stock.adjust(productId, request.delta(), request.reason().strip(), StockActor.SELLER).isEmpty()) {
                throw OrdersException.insufficientStock(stock.available(productId));
            }
            return new IdempotentResult(201, detail(product));
        });
    }

    private CatalogSellerProduct own(String apiKey, UUID productId) {
        return catalog.sellerProduct(apiKey, productId)
                .orElseThrow(() -> OrdersException.notFound("you have no product " + productId));
    }

    private SellerStockView.Detail detail(CatalogSellerProduct product) {
        StockView view = stock.view(product.id())
                .orElseGet(() -> new StockView(product.id(), 0, 0, 0, List.of()));
        return new SellerStockView.Detail(product.id(), product.sku(), product.title(), product.status(),
                view.available() + view.reserved(), view.reserved(), view.available(), view.sold(), view.movements());
    }

    private static SellerStockView.Item item(CatalogSellerProduct p, StockLevels l) {
        return new SellerStockView.Item(p.id(), p.sku(), p.title(), p.status(), l.available() + l.reserved(),
                l.reserved(), l.available(), l.sold());
    }
}
