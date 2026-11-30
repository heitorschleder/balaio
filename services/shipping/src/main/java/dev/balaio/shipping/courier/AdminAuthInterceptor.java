package dev.balaio.shipping.courier;

import dev.balaio.shipping.error.ShippingException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Guards the operator API with one shared token ({@code SHIPPING_ADMIN_TOKEN}). Without a token the
 * API does not exist (404). Runs before the body is read, so invalid bodies reveal nothing.
 */
@Component
class AdminAuthInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";

    private final byte[] adminToken;

    AdminAuthInterceptor(@Value("${shipping.admin-token:}") String adminToken) {
        this.adminToken = adminToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (adminToken.length == 0) {
            throw ShippingException.notFound("no such endpoint");
        }
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String presented = header != null && header.startsWith(BEARER) ? header.substring(BEARER.length()) : "";
        if (!MessageDigest.isEqual(adminToken, presented.getBytes(StandardCharsets.UTF_8))) {
            throw ShippingException.unauthenticated("send the operator token as 'Authorization: Bearer <token>'");
        }
        return true;
    }
}
