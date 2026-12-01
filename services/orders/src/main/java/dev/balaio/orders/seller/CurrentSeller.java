package dev.balaio.orders.seller;

/** Request attribute set by {@link SellerAuthInterceptor}: the {@code CatalogSeller} the request acts for. */
public final class CurrentSeller {

    public static final String ATTRIBUTE = "balaio.seller";

    private CurrentSeller() {}
}
