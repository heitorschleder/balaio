package dev.balaio.orders.invoice;

/**
 * Talão answered a 4xx: the same request will never succeed. {@code detail} is Talão's explanation, {@code slug}
 * the last part of its problem type ({@code invoice-not-cancellable}, say).
 */
class TalaoRefusedException extends RuntimeException {

    private final int status;
    private final String slug;
    private final String detail;

    TalaoRefusedException(int status, String slug, String detail) {
        super("Talão refused the request (" + status + " " + slug + "): " + detail);
        this.status = status;
        this.slug = slug;
        this.detail = detail;
    }

    String slug() {
        return slug;
    }

    int status() {
        return status;
    }

    String detail() {
        return detail;
    }
}
