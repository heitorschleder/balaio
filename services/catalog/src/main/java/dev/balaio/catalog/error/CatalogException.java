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

    public static CatalogException duplicateSku(String sku, java.util.UUID existingId) {
        return new CatalogException("duplicate-sku", HttpStatus.CONFLICT,
                "SKU " + sku + " is already used by your product " + existingId);
    }

    public static CatalogException unknownCategory(String slug) {
        return new CatalogException("unknown-category", HttpStatus.UNPROCESSABLE_ENTITY,
                "category " + slug + " does not exist; GET /categories lists the valid ones");
    }

    public static CatalogException unsupportedCurrency(String currency) {
        return new CatalogException("unsupported-currency", HttpStatus.UNPROCESSABLE_ENTITY,
                "currency " + currency + " is not supported; the marketplace sells in BRL only");
    }

    public static CatalogException preconditionRequired() {
        return new CatalogException("precondition-required", HttpStatus.PRECONDITION_REQUIRED,
                "send If-Match with the ETag from your last read so concurrent edits are not lost");
    }

    public static CatalogException versionMismatch(long currentVersion) {
        return new CatalogException("version-mismatch", HttpStatus.PRECONDITION_FAILED,
                "the product changed since you read it; its current version is " + currentVersion
                        + ", read it again and reapply your change");
    }
}
