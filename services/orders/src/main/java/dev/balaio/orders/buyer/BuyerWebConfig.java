package dev.balaio.orders.buyer;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class BuyerWebConfig implements WebMvcConfigurer {

    private final BuyerAuthInterceptor buyerAuth;

    BuyerWebConfig(BuyerAuthInterceptor buyerAuth) {
        this.buyerAuth = buyerAuth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(buyerAuth).addPathPatterns("/buyers/me", "/buyers/me/**", "/buyers/sessions/current");
    }
}
