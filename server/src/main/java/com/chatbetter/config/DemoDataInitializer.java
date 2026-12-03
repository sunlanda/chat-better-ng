package com.chatbetter.config;

import com.chatbetter.knowledge.WidgetPosition;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import com.chatbetter.user.User;
import com.chatbetter.user.UserRepository;
import com.chatbetter.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
@Order(1)
@ConditionalOnProperty(prefix = "app.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final AppProperties properties;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DemoDataInitializer(AppProperties properties,
                               TenantRepository tenantRepository,
                               UserRepository userRepository,
                               PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Seed seed = properties.getSeed();
        String slug = seed.getTenantSlug().trim().toLowerCase(Locale.ROOT);
        Tenant tenant = tenantRepository.findBySlug(slug).orElseGet(() -> {
            if (tenantRepository.existsByPublicKey(seed.getPublicKey())) {
                throw new IllegalStateException("Seed public key is already used by another tenant: " + seed.getPublicKey());
            }
            Tenant created = new Tenant();
            created.setSlug(slug);
            created.setName(seed.getTenantName());
            created.setPublicKey(seed.getPublicKey());
            created.setWidgetTitle("Demo Assistant");
            created.setWelcomeMessage("你好！我是 Demo 智能助手。问我产品、安装或售后问题吧。");
            created.setPrimaryColor("#4f46e5");
            created.setWidgetPosition(WidgetPosition.BOTTOM_RIGHT);
            created.setLocale("zh-CN");
            created.setAllowedOrigins(List.of("*"));
            created.setEnabled(true);
            Tenant saved = tenantRepository.save(created);
            log.info("Created demo tenant '{}' (publicKey={})", slug, saved.getPublicKey());
            return saved;
        });

        boolean created = false;
        TenantContext.set(tenant.getId());
        try {
            if (userRepository.findByEmailIgnoreCase(seed.getAdminEmail().trim()).isEmpty()) {
                User user = new User();
                user.setTenantId(tenant.getId());
                user.setEmail(seed.getAdminEmail().trim().toLowerCase(Locale.ROOT));
                user.setPasswordHash(passwordEncoder.encode(seed.getAdminPassword()));
                user.setDisplayName(seed.getAdminDisplayName());
                user.setRole(UserRole.OWNER);
                user.setEnabled(true);
                userRepository.save(user);
                created = true;
                log.warn("Created demo admin '{}'. Change SEED_ADMIN_PASSWORD before exposing this service.",
                        user.getEmail());
            }
        } finally {
            TenantContext.clear();
        }
        if (created) {
            log.info("Demo login: tenantSlug='{}' email='{}' (password from SEED_ADMIN_PASSWORD)", slug, seed.getAdminEmail());
        }
    }
}
