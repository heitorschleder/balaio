package dev.balaio.orders.seller;

/**
 * Request attributes set by {@link SellerAuthInterceptor}: the {@code CatalogSeller} the request acts for, and
 * the seller's API key, which the stock API forwards to the catalog to read the seller's own products.
 */
public final class CurrentSeller {

    public static final String ATTRIBUTE = "balaio.seller";

    /** The bearer key, for this request only; never logged or cached. */
    public static final String API_KEY = "balaio.seller.key";

    private CurrentSeller() {}
}
