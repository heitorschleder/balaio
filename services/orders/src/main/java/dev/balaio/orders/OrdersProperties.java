package dev.balaio.orders;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orders")
public record OrdersProperties(String adminToken, Catalog catalog, Vintem vintem, Checkout checkout, Talao talao) {

    /** @param sellerCacheTtl how long a seller API key the catalog accepted is trusted without asking again */
    public record Catalog(URI url, Duration sellerCacheTtl) {}

    /** @param webhookSecret empty disables the webhook endpoint */
    public record Vintem(URI baseUrl, String apiKey, String webhookSecret) {}

    public record Checkout(Duration reservationTtl) {}

    /** @param url Talão's base URL; empty turns invoicing off (ADR 0016) */
    public record Talao(String url) {

        public boolean enabled() {
            return url != null && !url.isBlank();
        }
    }
}
