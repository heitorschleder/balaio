package dev.balaio.orders.payment;

import dev.balaio.orders.OrdersProperties;
import dev.balaio.orders.error.OrdersException;
import dev.vintem.sdk.webhook.WebhookEvent;
import dev.vintem.sdk.webhook.WebhookVerificationException;
import dev.vintem.sdk.webhook.Webhooks;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives vintem's payment events so a paid Pix charge confirms its order within a second instead
 * of at the next poll. Only a shortcut: the reconciler reaches the same state without it.
 */
@RestController
class VintemWebhookController {

    private final String secret;
    private final AttemptRepository attempts;
    private final OrderSaga saga;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    VintemWebhookController(OrdersProperties properties, AttemptRepository attempts, OrderSaga saga, JdbcClient jdbc,
            TransactionTemplate tx) {
        this.secret = properties.vintem().webhookSecret();
        this.attempts = attempts;
        this.saga = saga;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** The body is taken as raw bytes: the signature covers them exactly as sent. */
    @PostMapping("/webhooks/vintem")
    ResponseEntity<Void> receive(HttpServletRequest request, @RequestBody byte[] body) {
        if (secret == null || secret.isBlank()) {
            throw OrdersException.notFound("no such endpoint");
        }
        WebhookEvent event;
        try {
            event = Webhooks.verify(secret, headers(request), body);
        } catch (WebhookVerificationException | IllegalArgumentException e) {
            throw OrdersException.invalidSignature(e.getMessage());
        }
        if (event.payment() == null || event.payment().id() == null) {
            return ResponseEntity.ok().build();
        }
        // The event id is recorded in the same transaction that applies it: a failure rolls both back
        // and vintem's redelivery gets another chance; a redelivery after success changes nothing.
        tx.executeWithoutResult(status -> {
            int inserted = jdbc.sql("INSERT INTO webhook_event (id) VALUES (:id) ON CONFLICT (id) DO NOTHING")
                    .param("id", event.id()).update();
            if (inserted == 0) {
                return;
            }
            attempts.findByVintemPayment(event.payment().id()).ifPresent(attempt -> {
                if (saga.apply(attempt.id(), event.payment()) != NextAction.NONE) {
                    attempts.scheduleCheckNow(attempt.id()); // capture, void or refund on the next pass
                }
            });
        });
        return ResponseEntity.ok().build();
    }

    private static Map<String, String> headers(HttpServletRequest request) {
        var headers = new HashMap<String, String>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name, request.getHeader(name));
        }
        return headers;
    }
}
