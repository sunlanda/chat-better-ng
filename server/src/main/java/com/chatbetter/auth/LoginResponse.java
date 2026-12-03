package com.chatbetter.auth;

import com.chatbetter.tenant.TenantSummary;
import com.chatbetter.user.UserSummary;

import java.time.Instant;

public record LoginResponse(
        String token,
        Instant expiresAt,
        UserSummary user,
        TenantSummary tenant
) {
}
