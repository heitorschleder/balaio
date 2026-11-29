package dev.balaio.catalog.seller;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class WebConfig implements WebMvcConfigurer {

    private final SellerAuthInterceptor sellerAuth;
    private final AdminAuthInterceptor adminAuth;

    WebConfig(SellerAuthInterceptor sellerAuth, AdminAuthInterceptor adminAuth) {
        this.sellerAuth = sellerAuth;
        this.adminAuth = adminAuth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(sellerAuth).addPathPatterns("/seller/**");
        registry.addInterceptor(adminAuth).addPathPatterns("/admin/**");
    }
}
