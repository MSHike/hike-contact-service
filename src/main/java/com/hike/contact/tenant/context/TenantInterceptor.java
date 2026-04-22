package com.hike.contact.tenant.context;

import com.hike.contact.tenant.routing.TenantDataSourceManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Slf4j
@Component
@RequiredArgsConstructor
public class TenantInterceptor implements HandlerInterceptor {

    private static final String TENANT_HEADER = "X-Api-Domain";

    private final TenantDataSourceManager tenantDataSourceManager;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {

        String apiDomain = request.getHeader(TENANT_HEADER);

        if (apiDomain == null || apiDomain.isBlank()) {
            log.warn("Missing or blank {} header on request: {} {}",
                    TENANT_HEADER, request.getMethod(), request.getRequestURI());
            response.sendError(HttpStatus.BAD_REQUEST.value(),
                    "Missing required header: " + TENANT_HEADER);
            return false;
        }

        apiDomain = apiDomain.trim().toLowerCase();

        tenantDataSourceManager.ensureDataSource(apiDomain);
        TenantContext.setTenantId(apiDomain);

        log.debug("Tenant context set to '{}'", apiDomain);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        TenantContext.clear();
    }
}
