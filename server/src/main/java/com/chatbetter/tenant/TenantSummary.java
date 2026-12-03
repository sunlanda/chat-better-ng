package com.chatbetter.tenant;

import java.util.UUID;

public record TenantSummary(UUID id, String slug, String name, String publicKey) {

    public static TenantSummary from(Tenant tenant) {
        return new TenantSummary(tenant.getId(), tenant.getSlug(), tenant.getName(), tenant.getPublicKey());
    }
}
