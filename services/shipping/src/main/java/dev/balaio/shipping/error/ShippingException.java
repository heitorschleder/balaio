package dev.balaio.shipping.error;

import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class ShippingException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;

    private ShippingException(String slug, HttpStatus status, String detail) {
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

    public static ShippingException validation(String detail) {
        return new ShippingException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static ShippingException notFound(String detail) {
        return new ShippingException("not-found", HttpStatus.NOT_FOUND, detail);
    }

    public static ShippingException unauthenticated(String detail) {
        return new ShippingException("unauthenticated", HttpStatus.UNAUTHORIZED, detail);
    }

    public static ShippingException shipmentTaken() {
        return new ShippingException("shipment-taken", HttpStatus.CONFLICT,
                "another courier took this shipment; pick another one from the available list");
    }

    public static ShippingException invalidTransition(String status, String action) {
        return new ShippingException("invalid-transition", HttpStatus.CONFLICT,
                "a shipment that is " + status + " cannot be " + action);
    }
}
