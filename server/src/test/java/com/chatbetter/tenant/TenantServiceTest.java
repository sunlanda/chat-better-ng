package com.chatbetter.tenant;

import com.chatbetter.common.ApiException;
import com.chatbetter.knowledge.WidgetPosition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class TenantServiceTest {

    @Autowired
    private TenantService tenantService;
    @Autowired
    private TenantRepository tenantRepository;

    private Tenant tenant;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        String suffix = java.util.UUID.randomUUID().toString().substring(0, 8);

        tenant = new Tenant();
        tenant.setSlug("tenant-" + suffix);
        tenant.setName("Settings Test");
        tenant.setPublicKey("pk_settings_" + suffix);
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant = tenantRepository.save(tenant);
        TenantContext.set(tenant.getId());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void normalizesOriginsAndDropsDuplicates() {
        WidgetSettingsRequest request = new WidgetSettingsRequest(
                "  Acme Assistant  ",
                "  你好！  ",
                "#0F766E",
                WidgetPosition.BOTTOM_LEFT,
                Arrays.asList(
                        "https://Example.COM",
                        "https://example.com",
                        "HTTP://Localhost:3000/ignored-path",
                        "https://example.com:8443",
                        " * "
                )
        );

        WidgetSettings widget = tenantService.updateWidget(request);

        assertThat(widget.title()).isEqualTo("Acme Assistant");
        assertThat(widget.welcomeMessage()).isEqualTo("你好！");
        assertThat(widget.primaryColor()).isEqualTo("#0f766e");
        assertThat(widget.position()).isEqualTo(WidgetPosition.BOTTOM_LEFT);
        assertThat(widget.allowedOrigins())
                .containsExactly("https://example.com", "http://localhost:3000", "https://example.com:8443", "*");
    }

    @Test
    void rejectsOriginsThatAreNotHttpOrHttps() {
        WidgetSettingsRequest request = new WidgetSettingsRequest(
                "Assistant", "Hello", "#4f46e5", WidgetPosition.BOTTOM_RIGHT, List.of("ftp://example.com"));

        assertThatThrownBy(() -> tenantService.updateWidget(request))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("INVALID_ORIGIN"));
    }

    @Test
    void rejectsOriginsWithoutHost() {
        WidgetSettingsRequest request = new WidgetSettingsRequest(
                "Assistant", "Hello", "#4f46e5", WidgetPosition.BOTTOM_RIGHT, List.of("https://"));

        assertThatThrownBy(() -> tenantService.updateWidget(request))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rotatesPublicKeyToANewUnpredictableValue() {
        String previous = tenant.getPublicKey();

        String rotated = tenantService.rotatePublicKey();

        assertThat(rotated).startsWith("pk_").hasSize(51);
        assertThat(rotated).isNotEqualTo(previous);
        assertThat(tenantRepository.findByPublicKey(rotated)).isPresent();
        assertThat(tenantRepository.findByPublicKey(previous)).isEmpty();
    }

    @Test
    void publicConfigReturnsTenantBrandingAndSuggestions() {
        TenantService.PublicWidgetConfig config = tenantService.publicConfig(tenant.getPublicKey());

        assertThat(config.tenantName()).isEqualTo("Settings Test");
        assertThat(config.title()).isEqualTo("Assistant");
        assertThat(config.suggestions()).isNotEmpty();
        assertThat(config.position()).isEqualTo(WidgetPosition.BOTTOM_RIGHT);
    }

    @Test
    void publicConfigHidesDisabledTenants() {
        tenant.setEnabled(false);
        tenantRepository.save(tenant);

        assertThatThrownBy(() -> tenantService.publicConfig(tenant.getPublicKey()))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("EMBED_NOT_FOUND"));
    }

    @Test
    void publicConfigRejectsUnknownKeys() {
        assertThatThrownBy(() -> tenantService.publicConfig("pk_does_not_exist"))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getStatus().value()).isEqualTo(404));
    }
}
