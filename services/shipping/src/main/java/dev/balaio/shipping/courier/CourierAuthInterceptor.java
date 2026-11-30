package dev.balaio.shipping.courier;

import dev.balaio.shipping.error.ShippingException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.servlet.HandlerInterceptor;

/** Resolves {@code Authorization: Bearer ck_test_...} to a courier on {@code /courier/**}, before the body is read. */
@Component
class CourierAuthInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";

    private final CourierRepository couriers;

    CourierAuthInterceptor(CourierRepository couriers) {
        this.couriers = couriers;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (CorsUtils.isPreFlightRequest(request)) {
            return true; // a browser preflight carries no credentials; the CORS handler answers it
        }
        Courier courier = Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION))
                .filter(header -> header.startsWith(BEARER))
                .map(header -> header.substring(BEARER.length()).trim())
                .filter(CourierKeys::looksValid)
                .flatMap(key -> couriers.findByKeyHash(CourierKeys.hash(key)))
                .orElseThrow(() -> ShippingException.unauthenticated(
                        "send a valid courier API key as 'Authorization: Bearer ck_test_...'"));
        request.setAttribute(Courier.ATTRIBUTE, courier);
        return true;
    }
}
