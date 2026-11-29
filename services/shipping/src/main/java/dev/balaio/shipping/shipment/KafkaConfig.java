package dev.balaio.shipping.shipment;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class KafkaConfig {

    /**
     * A malformed event is logged and skipped: retrying cannot fix it. Anything else (the database is
     * down, a bug) is retried every 2 s without limit, so no event is ever dropped for a transient reason;
     * the consumer lag shows that it is stuck.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        var handler = new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
