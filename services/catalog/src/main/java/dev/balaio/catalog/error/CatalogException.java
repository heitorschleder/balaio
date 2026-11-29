package dev.balaio.catalog.error;

import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class CatalogException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;

    private CatalogException(String slug, HttpStatus status, String detail) {
        super(detail);
        this.slug = slug;
        this.status = status;
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    public static CatalogException validation(String detail) {
        return new CatalogException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static CatalogException notFound(String detail) {
        return new CatalogException("not-found", HttpStatus.NOT_FOUND, detail);
    }

    public static CatalogException unauthenticated(String detail) {
        return new CatalogException("unauthenticated", HttpStatus.UNAUTHORIZED, detail);
    }

    public static CatalogException sellerExists(String slug) {
        return new CatalogException("seller-exists", HttpStatus.CONFLICT, "seller " + slug + " already exists");
    }
}
