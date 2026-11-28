package com.youshu.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.method.HandlerMethod;

@Configuration
public class AuthWebConfig implements WebMvcConfigurer {
    public static final String SESSION_ATTRIBUTE = "youshu.session";
    private final AuthService auth;

    public AuthWebConfig(AuthService auth) { this.auth = auth; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                response.setHeader("Cache-Control", "no-store");
                if (handler instanceof HandlerMethod method && method.getBeanType() == AuthController.class
                        && method.getMethod().getName().equals("login")) return true;
                request.setAttribute(SESSION_ATTRIBUTE, auth.authenticate(request.getHeader("Authorization")));
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
