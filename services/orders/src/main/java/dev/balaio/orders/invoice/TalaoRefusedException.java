package dev.balaio.orders.invoice;

/** Talão answered a 4xx: the same request will never succeed. {@code detail} is Talão's explanation. */
class TalaoRefusedException extends RuntimeException {

    private final int status;
    private final String detail;

    TalaoRefusedException(int status, String detail) {
        super("Talão refused the request (" + status + "): " + detail);
        this.status = status;
        this.detail = detail;
    }

    int status() {
        return status;
    }

    String detail() {
        return detail;
    }
}
