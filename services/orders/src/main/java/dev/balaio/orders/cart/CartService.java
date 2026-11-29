package dev.balaio.orders.cart;

import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.catalog.CatalogProduct;
import dev.balaio.orders.error.OrdersException;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CartService {

    public static final int MAX_LINES = 30;
    public static final int MAX_QUANTITY = 10;

    private final CartRepository carts;
    private final CatalogClient catalog;
    private final TransactionTemplate tx;

    public CartService(CartRepository carts, CatalogClient catalog, TransactionTemplate tx) {
        this.carts = carts;
        this.catalog = catalog;
        this.tx = tx;
    }

    public UUID create() {
        UUID id = UUID.randomUUID();
        carts.insert(id);
        return id;
    }

    /** Sets the quantity of a product (not adds to it), so repeating the request changes nothing. */
    public void setItem(UUID cartId, UUID productId, int quantity) {
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw OrdersException.validation("quantity must be 1 to " + MAX_QUANTITY);
        }
        requireCart(cartId);
        catalog.get(productId).orElseThrow(() -> OrdersException.unknownProduct(productId));
        // The catalog call stays outside the transaction; the cart row is locked only for the write.
        tx.executeWithoutResult(status -> {
            lockOpen(cartId);
            var items = carts.items(cartId);
            boolean present = items.stream().anyMatch(item -> item.productId().equals(productId));
            if (!present && items.size() >= MAX_LINES) {
                throw OrdersException.cartFull(MAX_LINES);
            }
            carts.upsertItem(cartId, productId, quantity);
        });
    }

    public void removeItem(UUID cartId, UUID productId) {
        tx.executeWithoutResult(status -> {
            lockOpen(cartId);
            carts.removeItem(cartId, productId);
        });
    }

    public CartView view(UUID cartId) {
        var cart = requireCart(cartId);
        var lines = new ArrayList<CartView.Line>();
        long subtotal = 0;
        for (var item : carts.items(cartId)) {
            CatalogProduct product = catalog.get(item.productId()).orElse(null);
            if (product == null) {
                lines.add(new CartView.Line(item.productId(), item.quantity(), false, null, null, null, null));
                continue;
            }
            long lineTotal = Math.multiplyExact(product.priceMinor(), item.quantity());
            subtotal += lineTotal;
            lines.add(new CartView.Line(item.productId(), item.quantity(), true, product.title(),
                    product.seller().name(), product.priceMinor(), lineTotal));
        }
        return new CartView(cart.id(), cart.status(), cart.orderId(), lines, subtotal, "BRL");
    }

    private CartRepository.Cart requireCart(UUID cartId) {
        return carts.find(cartId).orElseThrow(() -> OrdersException.notFound("cart " + cartId + " does not exist"));
    }

    private void lockOpen(UUID cartId) {
        var cart = carts.lock(cartId).orElseThrow(() -> OrdersException.notFound("cart " + cartId + " does not exist"));
        if (cart.orderId() != null) {
            throw OrdersException.cartCheckedOut(cart.orderId());
        }
    }
}
