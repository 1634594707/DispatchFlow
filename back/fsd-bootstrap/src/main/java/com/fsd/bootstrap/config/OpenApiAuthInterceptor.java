package com.fsd.bootstrap.config;

import com.fsd.dispatch.service.OpenApiAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class OpenApiAuthInterceptor implements HandlerInterceptor {

    private final OpenApiAccessService accessService;

    public OpenApiAuthInterceptor(OpenApiAccessService accessService) {
        this.accessService = accessService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 仅从请求头读取，避免凭证进入 URL 和访问日志。
        var identity = accessService.authenticate(request.getHeader("X-Api-Key"));
        request.setAttribute("openApiKeyId", identity.id());
        request.setAttribute("openApiKeyName", identity.name());
        return true;
    }
}
