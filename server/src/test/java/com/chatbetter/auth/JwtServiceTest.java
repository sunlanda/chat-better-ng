package com.chatbetter.auth;

import com.chatbetter.config.AppProperties;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.user.User;
import com.chatbetter.user.UserRole;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    @Test
    void issuesAndParsesTenantScopedToken() {
        AppProperties properties = new AppProperties();
        properties.getSecurity().setJwtSecret("unit-test-secret-0123456789abcdef0123456789abcdef");
        JwtService service = new JwtService(properties);

        Tenant tenant = new Tenant();
        tenant.setId(UUID.randomUUID());
        tenant.setSlug("demo");

        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("admin@example.com");
        user.setDisplayName("Admin");
        user.setRole(UserRole.OWNER);

        JwtService.IssuedToken issued = service.issue(user, tenant);
        AuthPrincipal principal = service.parse(issued.token());

        assertThat(principal.userId()).isEqualTo(user.getId());
        assertThat(principal.tenantId()).isEqualTo(tenant.getId());
        assertThat(principal.role()).isEqualTo(UserRole.OWNER);
        assertThat(principal.email()).isEqualTo("admin@example.com");
    }
}
