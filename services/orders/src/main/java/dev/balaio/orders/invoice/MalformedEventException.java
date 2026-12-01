package dev.balaio.orders.invoice;

/** An {@code order.confirmed} record that no retry can make readable; the consumer logs and skips it. */
class MalformedEventException extends RuntimeException {

    MalformedEventException(String message) {
        super(message);
    }

    MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
