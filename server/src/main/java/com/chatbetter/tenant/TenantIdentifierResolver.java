package com.chatbetter.tenant;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Supplies the value Hibernate uses for fields annotated with {@code @TenantId}.
 * The sentinel UUID is used only for operations on non-tenant-scoped tables
 * (for example resolving a tenant by public key, or logging in).
 */
@Component
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {

    public static final UUID PUBLIC_SCOPE = new UUID(0L, 0L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        UUID tenantId = TenantContext.get();
        return tenantId == null ? PUBLIC_SCOPE : tenantId;
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }
}
