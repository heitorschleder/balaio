package dev.balaio.shipping.shipment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.UUID;

/**
 * The {@code order.confirmed} event published by the orders service on {@code balaio.orders.v1}
 * (ADR 0008). Shipping reads only what it needs and ignores fields it does not know.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderConfirmed(UUID orderId, Address shippingAddress, List<Package> packages) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Address(String recipient, String street, String number, String complement, String district,
            String city, String state, String postalCode) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Package(UUID sellerId, String sellerName, List<Item> items) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(UUID productId, String sku, String title, int quantity) {}

    /** @throws MalformedEventException when something shipping needs is missing */
    public OrderConfirmed validate() {
        require(orderId != null, "orderId is missing");
        require(shippingAddress != null, "shippingAddress is missing (order placed before addresses existed?)");
        require(present(shippingAddress.recipient()) && present(shippingAddress.street())
                && present(shippingAddress.number()) && present(shippingAddress.district())
                && present(shippingAddress.city()), "shippingAddress is incomplete");
        require(shippingAddress.state() != null && shippingAddress.state().matches("[A-Z]{2}"), "state must be a UF");
        require(shippingAddress.postalCode() != null && shippingAddress.postalCode().matches("\\d{8}"),
                "postalCode must be 8 digits");
        require(packages != null && !packages.isEmpty(), "packages are missing");
        for (Package p : packages) {
            require(p.sellerId() != null && present(p.sellerName()), "a package has no seller");
            require(p.items() != null && !p.items().isEmpty(), "a package has no items");
            for (Item item : p.items()) {
                require(item.productId() != null && present(item.title()) && item.quantity() > 0, "an item is incomplete");
            }
        }
        return this;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new MalformedEventException("order.confirmed: " + message);
        }
    }
}
