package dev.balaio.orders.buyer;

import dev.balaio.orders.error.OrdersException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Resolves {@code Authorization: Bearer bs_...} to the signed-in buyer, or answers 401. */
@Component
class BuyerAuthInterceptor implements HandlerInterceptor {

    private final BuyerService buyers;

    BuyerAuthInterceptor(BuyerService buyers) {
        this.buyers = buyers;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        CurrentBuyer buyer = bearer(request.getHeader(HttpHeaders.AUTHORIZATION))
                .flatMap(buyers::resolve)
                .orElseThrow(() -> OrdersException.unauthenticated("sign in again: the buyer session is missing or ended"));
        request.setAttribute(CurrentBuyer.ATTRIBUTE, buyer);
        return true;
    }

    static Optional<String> bearer(String header) {
        return Optional.ofNullable(header).filter(h -> h.startsWith("Bearer ")).map(h -> h.substring(7).trim());
    }
}
