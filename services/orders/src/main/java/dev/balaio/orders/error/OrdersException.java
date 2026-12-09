package dev.balaio.orders.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation or an unavailable dependency, rendered as RFC 7807 problem+json. */
public class OrdersException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;
    private final Integer retryAfterSeconds;

    private OrdersException(String slug, HttpStatus status, String detail, Integer retryAfterSeconds) {
        super(detail);
        this.slug = slug;
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    private OrdersException(String slug, HttpStatus status, String detail) {
        this(slug, status, detail, null);
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    /** Sent as {@code Retry-After} when not null. */
    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public static OrdersException validation(String detail) {
        return new OrdersException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static OrdersException badRequest(String detail) {
        return new OrdersException("validation", HttpStatus.BAD_REQUEST, detail);
    }

    public static OrdersException notFound(String detail) {
        return new OrdersException("not-found", HttpStatus.NOT_FOUND, detail);
    }

    public static OrdersException unauthenticated(String detail) {
        return new OrdersException("unauthenticated", HttpStatus.UNAUTHORIZED, detail);
    }

    public static OrdersException emailTaken() {
        return new OrdersException("email-taken", HttpStatus.CONFLICT,
                "an account with this email already exists; sign in instead");
    }

    public static OrdersException invalidCredentials() {
        return new OrdersException("invalid-credentials", HttpStatus.UNAUTHORIZED, "email or password is wrong");
    }

    public static OrdersException tooManyAttempts(java.time.Duration remaining) {
        long seconds = Math.max(1, (remaining.toMillis() + 999) / 1000);
        return new OrdersException("too-many-attempts", HttpStatus.TOO_MANY_REQUESTS,
                "too many failed sign-ins for this email; try again in " + ((seconds + 59) / 60) + " minutes",
                (int) seconds);
    }

    public static OrdersException catalogUnavailable() {
        return new OrdersException("catalog-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
                "the catalog is not answering; try again in a few seconds", 5);
    }

    public static OrdersException unknownProduct(UUID productId) {
        return new OrdersException("unknown-product", HttpStatus.UNPROCESSABLE_ENTITY,
                "product " + productId + " is not for sale");
    }

    public static OrdersException cartCheckedOut(UUID orderId) {
        return new OrdersException("cart-checked-out", HttpStatus.CONFLICT,
                "this cart was already checked out as order " + orderId + "; start a new cart");
    }

    public static OrdersException cartFull(int maxLines) {
        return new OrdersException("cart-full", HttpStatus.UNPROCESSABLE_ENTITY,
                "a cart holds at most " + maxLines + " different products");
    }

    public static OrdersException cartEmpty() {
        return new OrdersException("cart-empty", HttpStatus.UNPROCESSABLE_ENTITY, "add a product before checking out");
    }

    public static OrdersException productUnavailable(String detail) {
        return new OrdersException("product-unavailable", HttpStatus.CONFLICT, detail);
    }

    public static OrdersException outOfStock(String detail) {
        return new OrdersException("out-of-stock", HttpStatus.CONFLICT, detail);
    }

    public static OrdersException idempotencyConflict(String detail) {
        return new OrdersException("idempotency-conflict", HttpStatus.CONFLICT, detail);
    }

    public static OrdersException paymentInProgress() {
        return new OrdersException("payment-in-progress", HttpStatus.CONFLICT,
                "a payment for this order is being processed; wait for its result or retry with the same Idempotency-Key", 2);
    }

    public static OrdersException orderConfirmed(UUID orderId) {
        return new OrdersException("order-confirmed", HttpStatus.CONFLICT, "order " + orderId + " is already paid");
    }

    public static OrdersException orderRefunded(UUID orderId) {
        return new OrdersException("order-refunded", HttpStatus.CONFLICT, "order " + orderId + " was refunded");
    }

    public static OrdersException orderCancelled(UUID orderId) {
        return new OrdersException("order-cancelled", HttpStatus.CONFLICT, "order " + orderId + " was cancelled");
    }

    public static OrdersException orderExpired(UUID orderId) {
        return new OrdersException("order-expired", HttpStatus.CONFLICT,
                "order " + orderId + " was not paid in time and its items were released");
    }

    public static OrdersException paymentDeclined(String reason) {
        return new OrdersException("payment-declined", HttpStatus.PAYMENT_REQUIRED,
                "the card was declined (" + reason + "); pay again with another card and a new Idempotency-Key");
    }

    public static OrdersException paymentRejected(String detail) {
        return new OrdersException("payment-rejected", HttpStatus.UNPROCESSABLE_ENTITY,
                "the payments service rejected the payment: " + detail);
    }

    public static OrdersException paymentClosed(String status) {
        return new OrdersException("payment-closed", HttpStatus.CONFLICT,
                "this payment ended without paying the order (" + status + "); pay again with a new Idempotency-Key");
    }

    public static OrdersException paymentUnavailable() {
        return new OrdersException("payment-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
                "the payments service did not answer; retry with the same Idempotency-Key, which cannot charge twice", 5);
    }

    public static OrdersException invoiceNotFound(UUID orderId, UUID sellerId) {
        return new OrdersException("invoice-not-found", HttpStatus.NOT_FOUND,
                "order " + orderId + " has no issued invoice from seller " + sellerId);
    }

    public static OrdersException talaoUnavailable() {
        return new OrdersException("talao-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
                "the invoice service is not answering; try again in a few seconds", 5);
    }

    public static OrdersException invalidSignature(String detail) {
        return new OrdersException("invalid-signature", HttpStatus.BAD_REQUEST, detail);
    }

    public static OrdersException insufficientStock(int available) {
        return new OrdersException("insufficient-stock", HttpStatus.CONFLICT,
                "only " + available + " units are available; reserved units cannot be written off");
    }
}
