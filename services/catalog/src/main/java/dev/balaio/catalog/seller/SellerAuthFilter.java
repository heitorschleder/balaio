package dev.balaio.catalog.seller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.balaio.catalog.error.ProblemHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Resolves {@code Authorization: Bearer <api key>} to a seller on the seller API ({@code /seller/**}) only. */
@Component
public class SellerAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final SellerRepository sellers;
    private final ObjectMapper json;

    public SellerAuthFilter(SellerRepository sellers, ObjectMapper json) {
        this.sellers = sellers;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !(path.equals("/seller") || path.startsWith("/seller/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<Seller> seller = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(ApiKeys::looksValid)
                .flatMap(key -> sellers.findByApiKeyHash(ApiKeys.hash(key)));
        if (seller.isEmpty()) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            json.writeValue(response.getOutputStream(), ProblemHandler.problem(HttpStatus.UNAUTHORIZED,
                    "unauthenticated", "send a valid seller API key as 'Authorization: Bearer bk_test_...'"));
            return;
        }
        request.setAttribute(CurrentSeller.ATTRIBUTE, seller.get());
        chain.doFilter(request, response);
    }
}
