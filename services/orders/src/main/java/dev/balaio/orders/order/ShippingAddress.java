package dev.balaio.orders.order;

/**
 * A Brazilian delivery address. {@code state} is the two-letter UF in upper case, {@code postalCode}
 * the CEP as 8 digits, {@code complement} may be null.
 */
public record ShippingAddress(String recipient, String street, String number, String complement, String district,
        String city, String state, String postalCode) {}
