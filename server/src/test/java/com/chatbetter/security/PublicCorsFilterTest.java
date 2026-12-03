package com.chatbetter.security;

import com.chatbetter.common.ProblemWriter;
import com.chatbetter.config.AppProperties;
import com.chatbetter.knowledge.WidgetPosition;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PublicCorsFilterTest {

    private TenantService tenantService;
    private PublicCorsFilter filter;
    private Tenant tenant;

    @BeforeEach
    void setUp() {
        tenantService = mock(TenantService.class);
        AppProperties properties = new AppProperties();
        properties.getSecurity().setEmbedOriginEnforcement(true);
        filter = new PublicCorsFilter(tenantService, properties, new ProblemWriter(new ObjectMapper()));

        tenant = new Tenant();
        tenant.setSlug("acme");
        tenant.setName("Acme");
        tenant.setPublicKey("pk_acme");
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant.setWidgetPosition(WidgetPosition.BOTTOM_RIGHT);
        tenant.setAllowedOrigins(List.of("https://shop.example.com"));
        when(tenantService.findByPublicKey("pk_acme")).thenReturn(Optional.of(tenant));
    }

    @Test
    void allowsConfiguredOriginAndAddsCorsHeaders() throws Exception {
        MockHttpServletRequest request = request("POST", "https://shop.example.com");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://shop.example.com");
        assertThat(response.getHeader("Vary")).contains("Origin");
        assertThat(response.getHeader("Access-Control-Allow-Methods")).contains("POST");
    }

    @Test
    void answersPreflightWithoutReachingTheController() throws Exception {
        MockHttpServletRequest request = request("OPTIONS", "https://shop.example.com");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getHeader("Access-Control-Max-Age")).isEqualTo("600");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void rejectsOriginsThatAreNotInTheAllowList() throws Exception {
        MockHttpServletRequest request = request("POST", "https://evil.example.net");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("ORIGIN_NOT_ALLOWED");
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void allowsSameOriginWhenNoOriginsAreConfigured() throws Exception {
        tenant.setAllowedOrigins(List.of());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/public/embed/pk_acme/chat");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);
        request.addHeader("Origin", "http://localhost:8080");

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("http://localhost:8080");
    }

    @Test
    void wildcardOriginAllowsAnySite() throws Exception {
        tenant.setAllowedOrigins(List.of("*"));
        MockHttpServletRequest request = request("POST", "https://any.example.org");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://any.example.org");
    }

    @Test
    void ignoresNonPublicRequests() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/documents");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();
    }

    private MockHttpServletRequest request(String method, String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest(method,
                "/api/v1/public/embed/pk_acme/chat/stream");
        request.addHeader("Origin", origin);
        return request;
    }
}
