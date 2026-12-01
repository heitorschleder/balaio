package dev.balaio.orders.seller;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class SellerWebConfig implements WebMvcConfigurer {

    private final SellerAuthInterceptor sellerAuth;

    SellerWebConfig(SellerAuthInterceptor sellerAuth) {
        this.sellerAuth = sellerAuth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(sellerAuth).addPathPatterns("/seller/**");
    }
}
