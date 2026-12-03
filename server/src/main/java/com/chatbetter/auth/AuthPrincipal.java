package com.chatbetter.auth;

import com.chatbetter.user.UserRole;

import java.util.UUID;

public record AuthPrincipal(
        UUID userId,
        UUID tenantId,
        String email,
        String displayName,
        UserRole role
) {
}
