package com.chatbetter.platform;

import com.chatbetter.common.ApiException;
import com.chatbetter.config.AppProperties;
import com.chatbetter.knowledge.WidgetPosition;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import com.chatbetter.tenant.TenantSummary;
import com.chatbetter.user.User;
import com.chatbetter.user.UserRepository;
import com.chatbetter.user.UserRole;
import com.chatbetter.user.UserSummary;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Bootstrap-only tenant provisioning. This is intentionally not part of the
 * tenant admin SPA: it is guarded by PLATFORM_ADMIN_KEY and is disabled when
 * that key is empty. Use it from a server-side onboarding job or a one-off curl.
 */
@RestController
@RequestMapping("/api/v1/platform")
public class PlatformTenantController {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppProperties properties;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public PlatformTenantController(AppProperties properties,
                                    TenantRepository tenantRepository,
                                    UserRepository userRepository,
                                    PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping("/tenants")
    public ResponseEntity<ProvisionResponse> create(@RequestHeader(value = "X-Platform-Key", required = false) String key,
                                                    @Valid @RequestBody PlatformTenantRequest request) {
        verifyKey(key);
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        if (tenantRepository.existsBySlug(slug)) {
            throw ApiException.conflict("TENANT_EXISTS", "该租户 Slug 已存在");
        }
        Tenant tenant = new Tenant();
        tenant.setSlug(slug);
        tenant.setName(request.name().strip());
        tenant.setPublicKey(newPublicKey());
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle(tenant.getName() + " 助手");
        tenant.setWelcomeMessage("你好！我是 " + tenant.getName() + " 的智能助手，有什么可以帮你？");
        tenant.setPrimaryColor("#4f46e5");
        tenant.setWidgetPosition(WidgetPosition.BOTTOM_RIGHT);
        tenant.setLocale("zh-CN");
        tenant.setEnabled(true);
        Tenant saved = tenantRepository.save(tenant);

        TenantContext.set(saved.getId());
        try {
            User user = new User();
            user.setTenantId(saved.getId());
            user.setEmail(request.adminEmail().trim().toLowerCase(Locale.ROOT));
            user.setPasswordHash(passwordEncoder.encode(request.adminPassword()));
            user.setDisplayName(request.adminDisplayName() == null || request.adminDisplayName().isBlank()
                    ? "Owner" : request.adminDisplayName().strip());
            user.setRole(UserRole.OWNER);
            user.setEnabled(true);
            userRepository.save(user);
            return ResponseEntity.status(HttpStatus.CREATED).body(new ProvisionResponse(
                    TenantSummary.from(saved), UserSummary.from(user), "租户已创建。请登录后台配置允许接入的网站域名。"
            ));
        } catch (RuntimeException e) {
            tenantRepository.delete(saved);
            throw e;
        } finally {
            TenantContext.clear();
        }
    }

    private void verifyKey(String provided) {
        String expected = properties.getPlatform().getAdminKey();
        if (expected == null || expected.isBlank()) {
            throw ApiException.notFound("PLATFORM_API_DISABLED", "平台租户开通接口未启用");
        }
        if (provided == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.unauthorized("PLATFORM_KEY_INVALID", "平台密钥不正确");
        }
    }

    private String newPublicKey() {
        String key;
        do {
            byte[] random = new byte[24];
            RANDOM.nextBytes(random);
            key = "pk_" + HexFormat.of().formatHex(random);
        } while (tenantRepository.existsByPublicKey(key));
        return key;
    }

    public record ProvisionResponse(TenantSummary tenant, UserSummary user, String message) {
    }
}
