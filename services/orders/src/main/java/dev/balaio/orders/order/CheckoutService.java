package dev.balaio.orders.order;

import dev.balaio.orders.OrdersProperties;
import dev.balaio.orders.cart.CartRepository;
import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.catalog.CatalogProduct;
import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.inventory.StockRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns a cart into an order: prices come from the catalog at this moment and are kept on the order,
 * and every unit is reserved in the same transaction that creates the order, or none is.
 */
@Service
public class CheckoutService {

    /**
     * @param taxId     the CPF as 11 digits, or null when the buyer gave none
     * @param accountId the signed-in buyer's account, or null for a guest checkout (ADR 0019)
     */
    public record Buyer(String name, String email, String taxId, UUID accountId) {}

    /** @param created false when the cart had been checked out before and this is that order */
    public record Result(UUID orderId, boolean created) {}

    private final CartRepository carts;
    private final OrderRepository orders;
    private final StockRepository stock;
    private final CatalogClient catalog;
    private final TransactionTemplate tx;
    private final OrdersProperties properties;
    private final Clock clock;

    public CheckoutService(CartRepository carts, OrderRepository orders, StockRepository stock, CatalogClient catalog,
            TransactionTemplate tx, OrdersProperties properties, Clock clock) {
        this.carts = carts;
        this.orders = orders;
        this.stock = stock;
        this.catalog = catalog;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
    }

    public Result checkout(UUID cartId, Buyer buyer, ShippingAddress address) {
        var cart = carts.find(cartId).orElseThrow(() -> OrdersException.notFound("cart " + cartId + " does not exist"));
        if (cart.orderId() != null) {
            return new Result(cart.orderId(), false);
        }
        // Catalog reads happen before the transaction so no row stays locked during HTTP calls.
        Map<UUID, CatalogProduct> products = new HashMap<>();
        List<UUID> missing = new ArrayList<>();
        for (var item : carts.items(cartId)) {
            catalog.get(item.productId()).ifPresentOrElse(p -> products.put(p.id(), p), () -> missing.add(item.productId()));
        }
        if (!missing.isEmpty()) {
            throw OrdersException.productUnavailable("no longer for sale, remove from the cart: "
                    + missing.stream().map(UUID::toString).collect(Collectors.joining(", ")));
        }
        return tx.execute(status -> createOrder(cartId, buyer, address, products));
    }

    private Result createOrder(UUID cartId, Buyer buyer, ShippingAddress address, Map<UUID, CatalogProduct> products) {
        var cart = carts.lock(cartId).orElseThrow();
        if (cart.orderId() != null) {
            return new Result(cart.orderId(), false); // a parallel checkout of the same cart won
        }
        // Read again under the lock: the cart may have changed since the catalog reads.
        var items = carts.items(cartId);
        if (items.isEmpty()) {
            throw OrdersException.cartEmpty();
        }
        UUID orderId = UUID.randomUUID();
        var lines = new ArrayList<OrderRepository.Line>();
        var short_ = new ArrayList<String>();
        long total = 0;
        // Product-id order, as Postgres sorts uuids (byte by byte, the order of their hex strings; Java's
        // UUID.compareTo differs): checkouts and releases sharing products lock stock rows in one order.
        for (var item : items.stream().sorted(Comparator.comparing(i -> i.productId().toString())).toList()) {
            CatalogProduct product = products.get(item.productId());
            if (product == null) {
                throw OrdersException.productUnavailable("the cart changed during checkout; review it and try again");
            }
            if (!stock.take(orderId, item.productId(), item.quantity())) {
                short_.add(product.title() + " (" + item.productId() + "): " + stock.available(item.productId()) + " left");
                continue;
            }
            lines.add(new OrderRepository.Line(product.id(), product.seller().id(), product.seller().name(), product.sku(),
                    product.title(), product.priceMinor(), item.quantity(),
                    product.category() == null ? null : product.category().slug()));
            total = Math.addExact(total, Math.multiplyExact(product.priceMinor(), item.quantity()));
        }
        if (!short_.isEmpty()) {
            // Throwing rolls back the units already taken for the other lines.
            throw OrdersException.outOfStock("not enough stock for " + String.join("; ", short_));
        }
        Instant now = clock.instant();
        orders.insert(new Order(orderId, cartId, OrderStatus.AWAITING_PAYMENT, buyer.name(), buyer.email(), buyer.taxId(), total, "BRL",
                null, null, null, now.plus(properties.checkout().reservationTtl()), now, 0), address, lines, buyer.accountId());
        for (var line : lines) {
            stock.reserve(orderId, line.productId(), line.quantity());
        }
        carts.markCheckedOut(cartId, orderId);
        return new Result(orderId, true);
    }
}
