package com.chatbetter.security;

import com.chatbetter.common.ProblemWriter;
import com.chatbetter.config.AppProperties;
import com.chatbetter.tenant.Tenant;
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
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class PublicCorsFilter extends OncePerRequestFilter {

    private static final Pattern PUBLIC_PATH = Pattern.compile("^/api/v1/public/embed/([^/]+)(?:/.*)?$");

    private final TenantService tenantService;
    private final AppProperties properties;
    private final ProblemWriter problemWriter;

    public PublicCorsFilter(TenantService tenantService, AppProperties properties, ProblemWriter problemWriter) {
        this.tenantService = tenantService;
        this.properties = properties;
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String publicKey = publicKey(request.getRequestURI());
        if (publicKey == null) {
            chain.doFilter(request, response);
            return;
        }
        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                return;
            }
            chain.doFilter(request, response);
            return;
        }
        Optional<Tenant> tenant = tenantService.findByPublicKey(publicKey);
        if (tenant.isEmpty() || !tenant.get().isEnabled()) {
            chain.doFilter(request, response);
            return;
        }
        String normalizedOrigin = normalize(origin);
        List<String> allowed = tenant.get().getAllowedOrigins();
        boolean enforcement = properties.getSecurity().isEmbedOriginEnforcement();
        boolean allowedOrigin = !enforcement
                || allowed.stream().anyMatch(value -> value.equals("*"))
                || allowed.stream().map(this::normalize).anyMatch(normalizedOrigin::equals)
                || (allowed.isEmpty() && isSameOrigin(request, normalizedOrigin));
        if (!allowedOrigin) {
            problemWriter.write(response, HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED",
                    "该网站域名未被允许接入客服挂件");
            return;
        }

        response.setHeader("Access-Control-Allow-Origin", origin);
        response.setHeader("Vary", "Origin");
        response.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        response.setHeader("Access-Control-Allow-Headers", "Content-Type, Accept, X-Request-Id");
        response.setHeader("Access-Control-Expose-Headers", "X-Request-Id");
        response.setHeader("Access-Control-Max-Age", "600");
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        chain.doFilter(request, response);
    }

    private String publicKey(String uri) {
        Matcher matcher = PUBLIC_PATH.matcher(uri);
        if (!matcher.matches()) {
            return null;
        }
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }

    private boolean isSameOrigin(HttpServletRequest request, String origin) {
        int port = request.getServerPort();
        String suffix = (port == 80 || port == 443) ? "" : ":" + port;
        String own = request.getScheme() + "://" + request.getServerName().toLowerCase(Locale.ROOT) + suffix;
        return normalize(own).equals(origin);
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
