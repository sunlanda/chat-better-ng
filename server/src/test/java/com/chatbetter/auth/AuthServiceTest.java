package com.chatbetter.auth;

import com.chatbetter.common.ApiException;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import com.chatbetter.user.User;
import com.chatbetter.user.UserRepository;
import com.chatbetter.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AuthServiceTest {

    private static final String PASSWORD = "InitialPassword123!";

    @Autowired
    private AuthService authService;
    @Autowired
    private TenantRepository tenantRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Tenant tenant;
    private User user;
    private String email;
    private String slug;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        slug = "auth-" + suffix;
        email = "admin-" + suffix + "@auth.test";

        tenant = new Tenant();
        tenant.setSlug(slug);
        tenant.setName("Auth Test");
        tenant.setPublicKey("pk_auth_" + suffix);
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant = tenantRepository.save(tenant);
        TenantContext.set(tenant.getId());

        user = new User();
        user.setTenantId(tenant.getId());
        user.setEmail(email);
        user.setDisplayName("Auth Admin");
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(UserRole.OWNER);
        user.setEnabled(true);
        user = userRepository.save(user);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void logsInWithValidCredentialsAndIssuesTenantScopedToken() {
        LoginResponse response = authService.login(
                new LoginRequest(slug.toUpperCase(), email.toUpperCase(), PASSWORD));

        assertThat(response.token()).isNotBlank();
        assertThat(response.user().id()).isEqualTo(user.getId());
        assertThat(response.tenant().slug()).isEqualTo(slug);
        assertThat(response.tenant().publicKey()).isEqualTo(tenant.getPublicKey());
        assertThat(response.expiresAt()).isAfter(java.time.Instant.now());
    }

    @Test
    void rejectsWrongPasswordWithGenericMessage() {
        assertThatThrownBy(() -> authService.login(
                new LoginRequest(slug, email, "wrong-password")))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("INVALID_CREDENTIALS");
                    assertThat(ex.getStatus().value()).isEqualTo(401);
                });
    }

    @Test
    void rejectsUnknownTenantWithoutLeakingWhichFieldWasWrong() {
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("no-such-tenant", email, PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void rejectsDisabledTenant() {
        tenant.setEnabled(false);
        tenantRepository.save(tenant);

        assertThatThrownBy(() -> authService.login(
                new LoginRequest(slug, email, PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("TENANT_DISABLED"));
    }

    @Test
    void rejectsDisabledUser() {
        user.setEnabled(false);
        userRepository.save(user);

        assertThatThrownBy(() -> authService.login(
                new LoginRequest(slug, email, PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("USER_DISABLED"));
    }

    @Test
    void changesPasswordAndInvalidatesTheOldOne() {
        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), tenant.getId(), user.getEmail(), user.getDisplayName(), UserRole.OWNER);

        authService.changePassword(principal,
                new ChangePasswordRequest(PASSWORD, "BrandNewPassword456!"));

        assertThatThrownBy(() -> authService.login(
                new LoginRequest(slug, email, PASSWORD)))
                .isInstanceOf(ApiException.class);

        LoginResponse response = authService.login(
                new LoginRequest(slug, email, "BrandNewPassword456!"));
        assertThat(response.token()).isNotBlank();
    }

    @Test
    void rejectsWrongCurrentPassword() {
        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), tenant.getId(), user.getEmail(), user.getDisplayName(), UserRole.OWNER);

        assertThatThrownBy(() -> authService.changePassword(principal,
                new ChangePasswordRequest("not-the-password", "AnotherPassword789!")))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("CURRENT_PASSWORD_INVALID"));
    }

    @Test
    void rejectsReusingTheSamePassword() {
        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), tenant.getId(), user.getEmail(), user.getDisplayName(), UserRole.OWNER);

        assertThatThrownBy(() -> authService.changePassword(principal,
                new ChangePasswordRequest(PASSWORD, PASSWORD)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("PASSWORD_UNCHANGED"));
    }

    @Test
    void meReturnsTheAuthenticatedUserAndTenant() {
        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), tenant.getId(), user.getEmail(), user.getDisplayName(), UserRole.OWNER);

        MeResponse response = authService.me(principal);

        assertThat(response.user().email()).isEqualTo(email);
        assertThat(response.tenant().id()).isEqualTo(tenant.getId());
    }
}

