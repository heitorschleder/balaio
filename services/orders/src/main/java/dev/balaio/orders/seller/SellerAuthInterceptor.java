package dev.balaio.orders.seller;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import dev.balaio.orders.OrdersProperties;
import dev.balaio.orders.catalog.CatalogClient;
import dev.balaio.orders.catalog.CatalogSeller;
import dev.balaio.orders.error.OrdersException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Resolves {@code Authorization: Bearer <seller API key>} on {@code /seller/**}. Sellers and their keys
 * live in the catalog, so the catalog is asked ({@code GET /seller/me}) and an accepted key is cached
 * for {@code orders.catalog.seller-cache-ttl}. Rejected keys are not cached, so a new key works at once.
 * A key in the wrong format is refused without asking. Catalog down → 503 (ADR 0015).
 */
@Component
class SellerAuthInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";

    private final CatalogClient catalog;
    private final Cache<String, CatalogSeller> accepted;

    SellerAuthInterceptor(CatalogClient catalog, OrdersProperties properties) {
        this.catalog = catalog;
        this.accepted = Caffeine.newBuilder()
                .expireAfterWrite(properties.catalog().sellerCacheTtl())
                .maximumSize(10_000)
                .build();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String key = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(SellerKeys::looksValid)
                .orElse(null);
        CatalogSeller seller = Optional.ofNullable(key)
                .flatMap(this::resolve)
                .orElseThrow(() -> OrdersException.unauthenticated(
                        "send your seller API key as 'Authorization: Bearer bk_test_...'"));
        request.setAttribute(CurrentSeller.ATTRIBUTE, seller);
        request.setAttribute(CurrentSeller.API_KEY, key);
        return true;
    }

    private Optional<CatalogSeller> resolve(String key) {
        String hash = SellerKeys.hash(key);
        CatalogSeller cached = accepted.getIfPresent(hash);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<CatalogSeller> seller = catalog.sellerForKey(key);
        seller.ifPresent(s -> accepted.put(hash, s));
        return seller;
    }
}
