package dev.balaio.catalog.seller;

/** Request attribute set by {@link SellerAuthInterceptor}: the {@link Seller} the request acts for. */
public final class CurrentSeller {

    public static final String ATTRIBUTE = "balaio.seller";

    private CurrentSeller() {}
}
