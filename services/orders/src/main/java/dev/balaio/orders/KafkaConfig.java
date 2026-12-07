package dev.balaio.orders;

import dev.balaio.orders.error.MalformedEventException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class KafkaConfig {

    /**
     * For every consumer here (invoicing, restock), the same policy as shipping's (ADR 0008). A malformed event is
     * logged and skipped: retrying cannot fix it. Anything else (Talão or the database down, a bug) is retried
     * every 2 s without limit, so an invoice or a restock is delayed, never lost; the consumer lag shows it.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        var handler = new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
