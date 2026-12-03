package com.chatbetter.tenant;

import com.chatbetter.common.ApiException;
import com.chatbetter.config.AppProperties;
import com.chatbetter.knowledge.WidgetPosition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class TenantService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantRepository tenantRepository;
    private final AppProperties properties;

    public TenantService(TenantRepository tenantRepository, AppProperties properties) {
        this.tenantRepository = tenantRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public TenantSettingsResponse settings() {
        Tenant tenant = currentTenant();
        AppProperties.Ai ai = properties.getAi();
        return new TenantSettingsResponse(
                TenantSummary.from(tenant),
                WidgetSettings.from(tenant),
                new TenantSettingsResponse.AiInfo(ai.getChatModel(), ai.getEmbeddingModel(), ai.isEnabled())
        );
    }

    @Transactional
    public WidgetSettings updateWidget(WidgetSettingsRequest request) {
        Tenant tenant = currentTenant();
        tenant.setWidgetTitle(request.title().strip());
        tenant.setWelcomeMessage(request.welcomeMessage().strip());
        tenant.setPrimaryColor(request.primaryColor().toLowerCase(Locale.ROOT));
        tenant.setWidgetPosition(request.position());
        tenant.setAllowedOrigins(normalizeOrigins(request.allowedOrigins()));
        return WidgetSettings.from(tenantRepository.save(tenant));
    }

    @Transactional
    public String rotatePublicKey() {
        Tenant tenant = currentTenant();
        String key;
        do {
            byte[] random = new byte[24];
            RANDOM.nextBytes(random);
            key = "pk_" + HexFormat.of().formatHex(random);
        } while (tenantRepository.existsByPublicKey(key));
        tenant.setPublicKey(key);
        tenantRepository.save(tenant);
        return key;
    }

    public Optional<Tenant> findByPublicKey(String publicKey) {
        if (publicKey == null || publicKey.isBlank() || publicKey.length() > 80) {
            return Optional.empty();
        }
        return tenantRepository.findByPublicKey(publicKey);
    }

    public Tenant requireActiveTenant(String publicKey) {
        return findByPublicKey(publicKey)
                .filter(Tenant::isEnabled)
                .orElseThrow(() -> ApiException.notFound("EMBED_NOT_FOUND", "客服挂件不存在或已停用"));
    }

    public PublicWidgetConfig publicConfig(String publicKey) {
        Tenant tenant = requireActiveTenant(publicKey);
        return new PublicWidgetConfig(
                tenant.getName(),
                tenant.getWidgetTitle(),
                tenant.getWelcomeMessage(),
                tenant.getPrimaryColor(),
                tenant.getWidgetPosition(),
                tenant.getLocale(),
                List.of("你们的产品主要解决什么问题？", "如何安装或开始使用？", "售后和退换政策是什么？")
        );
    }

    @Transactional(readOnly = true)
    public List<String> allowedOrigins(String publicKey) {
        return tenantRepository.findByPublicKey(publicKey)
                .map(tenant -> List.copyOf(tenant.getAllowedOrigins()))
                .orElse(List.of());
    }

    private Tenant currentTenant() {
        return tenantRepository.findById(TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("TENANT_NOT_FOUND", "租户不存在"));
    }

    private List<String> normalizeOrigins(List<String> input) {
        if (input == null) {
            return new ArrayList<>();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : input) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String origin = value.strip();
            if (origin.equals("*")) {
                result.add("*");
                continue;
            }
            try {
                URI uri = URI.create(origin);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                if (!scheme.equals("http") && !scheme.equals("https")) {
                    throw new IllegalArgumentException("Only http and https origins are allowed");
                }
                if (uri.getHost() == null) {
                    throw new IllegalArgumentException("Origin must include a host");
                }
                String normalized = scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT)
                        + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
                result.add(normalized);
            } catch (Exception e) {
                throw ApiException.badRequest("INVALID_ORIGIN", "来源域名格式不正确: " + value);
            }
        }
        return new ArrayList<>(result);
    }

    public record PublicWidgetConfig(
            String tenantName,
            String title,
            String welcomeMessage,
            String primaryColor,
            WidgetPosition position,
            String locale,
            List<String> suggestions
    ) {
    }
}
