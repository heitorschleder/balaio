package dev.balaio.shipping.shipment;

/** An event that can never be applied, however often it is retried. The consumer logs and skips it. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
