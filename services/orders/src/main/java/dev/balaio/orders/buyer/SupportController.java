package dev.balaio.orders.buyer;

import dev.balaio.orders.error.OrdersException;
import dev.balaio.orders.order.OrderView;
import dev.balaio.orders.order.OrderViews;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only access for Prosa's chat widget to the signed-in buyer's newest orders, with the session's support pass
 * ({@code sp_...}). The pass ends with the session; it reads what the buyer's own order ids already read (ADR 0019).
 */
@RestController
class SupportController {

    record SupportOrders(String buyerName, List<OrderView> orders) {}

    static final int NEWEST_ORDERS = 5;

    private final BuyerService buyers;
    private final BuyerOrders buyerOrders;
    private final OrderViews views;

    SupportController(BuyerService buyers, BuyerOrders buyerOrders, OrderViews views) {
        this.buyers = buyers;
        this.buyerOrders = buyerOrders;
        this.views = views;
    }

    @GetMapping("/support/orders")
    SupportOrders orders(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var buyer = BuyerService.bearer(authorization)
                .flatMap(buyers::resolvePass)
                .orElseThrow(() -> OrdersException.unauthenticated("the support pass is missing, unknown or ended"));
        var account = buyers.account(buyer.buyerId())
                .orElseThrow(() -> OrdersException.unauthenticated("the support pass is missing, unknown or ended"));
        return new SupportOrders(account.name(),
                buyerOrders.newestIds(buyer.buyerId(), NEWEST_ORDERS).stream().map(views::get).toList());
    }
}
