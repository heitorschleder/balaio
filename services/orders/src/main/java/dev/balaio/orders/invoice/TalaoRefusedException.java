package dev.balaio.orders.invoice;

/** Talão answered a 4xx: the same request will never succeed. {@code detail} is Talão's explanation. */
class TalaoRefusedException extends RuntimeException {

    private final String detail;

    TalaoRefusedException(int status, String detail) {
        super("Talão refused the request (" + status + "): " + detail);
        this.detail = detail;
    }

    String detail() {
        return detail;
    }
}
