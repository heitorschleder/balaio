package dev.balaio.orders.invoice;

/** Talão could not be reached or failed (5xx). Worth retrying: it says nothing about the request. */
class TalaoUnavailableException extends RuntimeException {

    TalaoUnavailableException(String message) {
        super(message);
    }

    TalaoUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
