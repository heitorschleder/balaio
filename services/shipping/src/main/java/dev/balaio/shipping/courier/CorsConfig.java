package dev.balaio.shipping.courier;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets the courier app's web build (Expo dev server, e2e build) call the courier API from another
 * origin. Native builds do not send an Origin and do not need this. Empty list (the default): no CORS.
 */
@Configuration
class CorsConfig implements WebMvcConfigurer {

    private final List<String> allowedOriginPatterns;

    CorsConfig(@Value("${shipping.courier.cors-allowed-origin-patterns:}") List<String> allowedOriginPatterns) {
        this.allowedOriginPatterns = allowedOriginPatterns.stream().map(String::strip).filter(p -> !p.isEmpty()).toList();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOriginPatterns.isEmpty()) {
            return;
        }
        registry.addMapping("/courier/**")
                .allowedOriginPatterns(allowedOriginPatterns.toArray(String[]::new))
                .allowedMethods("GET", "POST")
                .allowedHeaders("Authorization", "Content-Type")
                .maxAge(600);
    }
}
