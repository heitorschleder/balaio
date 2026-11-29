package dev.balaio.orders;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orders")
public record OrdersProperties(String adminToken, Catalog catalog, Vintem vintem, Checkout checkout) {

    public record Catalog(URI url) {}

    /** @param webhookSecret empty disables the webhook endpoint */
    public record Vintem(URI baseUrl, String apiKey, String webhookSecret) {}

    public record Checkout(Duration reservationTtl) {}
}
