package dev.balaio.shipping.courier;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class WebConfig implements WebMvcConfigurer {

    private final AdminAuthInterceptor adminAuth;
    private final CourierAuthInterceptor courierAuth;

    WebConfig(AdminAuthInterceptor adminAuth, CourierAuthInterceptor courierAuth) {
        this.adminAuth = adminAuth;
        this.courierAuth = courierAuth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminAuth).addPathPatterns("/admin/**");
        registry.addInterceptor(courierAuth).addPathPatterns("/courier/**");
    }
}
