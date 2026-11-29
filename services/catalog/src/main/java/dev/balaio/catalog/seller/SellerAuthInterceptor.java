package dev.balaio.catalog.seller;

import dev.balaio.catalog.error.CatalogException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Resolves {@code Authorization: Bearer <api key>} to a seller on the seller API. Registered for
 * {@code /seller/**} in {@link WebConfig}, so it matches exactly the paths that route to seller
 * handlers (decoded, without matrix parameters), and runs before the request body is read.
 */
@Component
class SellerAuthInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";

    private final SellerRepository sellers;

    SellerAuthInterceptor(SellerRepository sellers) {
        this.sellers = sellers;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Seller seller = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(ApiKeys::looksValid)
                .flatMap(key -> sellers.findByApiKeyHash(ApiKeys.hash(key)))
                .orElseThrow(() -> CatalogException.unauthenticated(
                        "send a valid seller API key as 'Authorization: Bearer bk_test_...'"));
        request.setAttribute(CurrentSeller.ATTRIBUTE, seller);
        return true;
    }
}
