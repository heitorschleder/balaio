package dev.balaio.orders.error;

/** A Kafka record that no retry can make readable; the consumer logs and skips it. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
