package dev.balaio.orders.invoice;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@ConditionalOnInvoicing
class InvoicingKafkaConfig {

    /**
     * The same policy as shipping's consumer (ADR 0008). A malformed event is logged and skipped: retrying
     * cannot fix it. Anything else (Talão or the database down, a bug) is retried every 2 s without limit, so
     * an invoice is delayed, never lost; the consumer lag shows that it is stuck.
     */
    @Bean
    DefaultErrorHandler invoicingErrorHandler() {
        var handler = new DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
