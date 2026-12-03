package com.chatbetter.security;

import com.chatbetter.common.ProblemWriter;
import com.chatbetter.common.RateLimiter;
import com.chatbetter.config.AppProperties;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class PublicWidgetFilter extends OncePerRequestFilter {

    private static final Pattern PUBLIC_PATH = Pattern.compile("^/api/v1/public/embed/([^/]+)(/.*)?$");

    private final TenantService tenantService;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;
    private final ProblemWriter problemWriter;

    public PublicWidgetFilter(TenantService tenantService,
                              RateLimiter rateLimiter,
                              AppProperties properties,
                              ProblemWriter problemWriter) {
        this.tenantService = tenantService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Matcher matcher = PUBLIC_PATH.matcher(request.getRequestURI());
        if (!matcher.matches()) {
            chain.doFilter(request, response);
            return;
        }
        String publicKey = URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
        String rest = matcher.group(2) == null ? "" : matcher.group(2);
        Optional<Tenant> tenant = tenantService.findByPublicKey(publicKey);
        if (tenant.isEmpty() || !tenant.get().isEnabled()) {
            problemWriter.write(response, HttpStatus.NOT_FOUND, "EMBED_NOT_FOUND", "客服挂件不存在或已停用");
            return;
        }
        if (properties.getRateLimit().isEnabled()
                && "POST".equalsIgnoreCase(request.getMethod())
                && (rest.endsWith("/chat") || rest.endsWith("/chat/stream"))) {
            String key = "chat:" + tenant.get().getId() + ":" + clientIp(request);
            if (!rateLimiter.allow(key,
                    properties.getRateLimit().getChatPerMinute(),
                    properties.getRateLimit().getChatBurst())) {
                response.setHeader("Retry-After", "30");
                problemWriter.write(response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                        "提问太频繁了，请稍后再试");
                return;
            }
        }

        UUID previous = TenantContext.get();
        TenantContext.set(tenant.get().getId());
        try {
            chain.doFilter(request, response);
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].strip();
        }
        return request.getRemoteAddr();
    }
}
