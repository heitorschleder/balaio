package dev.balaio.orders.payment;

import dev.balaio.orders.OrdersProperties;
import dev.vintem.sdk.VintemClient;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class VintemConfig {

    /**
     * Absent when no API key is configured: carts and checkout still work, payments answer 503.
     * One retry per call; the SDK reuses the idempotency key on it.
     */
    @Bean
    @ConditionalOnExpression("!'${orders.vintem.api-key:}'.isBlank()")
    VintemClient vintemClient(OrdersProperties properties) {
        return VintemClient.builder()
                .apiKey(properties.vintem().apiKey())
                .baseUrl(properties.vintem().baseUrl())
                .timeout(Duration.ofSeconds(5))
                .maxRetries(1)
                .build();
    }
}
