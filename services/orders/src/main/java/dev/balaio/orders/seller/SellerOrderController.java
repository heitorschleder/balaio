package dev.balaio.orders.seller;

import dev.balaio.orders.catalog.CatalogSeller;
import dev.balaio.orders.order.OrderStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The seller dashboard's order list. Authenticated by {@link SellerAuthInterceptor}. */
@RestController
class SellerOrderController {

    private final SellerOrders orders;

    SellerOrderController(SellerOrders orders) {
        this.orders = orders;
    }

    @GetMapping("/seller/orders")
    SellerOrderView.Page list(@RequestAttribute(CurrentSeller.ATTRIBUTE) CatalogSeller seller,
                              @RequestParam(required = false) OrderStatus status,
                              @RequestParam(defaultValue = "1") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return orders.list(seller.id(), status, page, size);
    }
}
