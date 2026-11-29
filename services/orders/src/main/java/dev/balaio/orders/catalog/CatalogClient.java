package dev.balaio.orders.catalog;

import dev.balaio.orders.OrdersProperties;
import dev.balaio.orders.error.OrdersException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Reads products from the catalog's public API. Only active products are found there, so an
 * archived or unpublished product reads as absent.
 */
@Component
public class CatalogClient {

    private final RestClient http;

    public CatalogClient(OrdersProperties properties) {
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().baseUrl(properties.catalog().url().toString()).requestFactory(factory).build();
    }

    /**
     * @throws OrdersException catalog-unavailable when the catalog cannot be reached or fails
     */
    public Optional<CatalogProduct> get(UUID productId) {
        try {
            return http.get().uri("/products/{id}", productId)
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                            return Optional.<CatalogProduct>empty();
                        }
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw OrdersException.catalogUnavailable();
                        }
                        return Optional.ofNullable(response.bodyTo(CatalogProduct.class));
                    });
        } catch (RestClientException e) {
            throw OrdersException.catalogUnavailable();
        }
    }
}
