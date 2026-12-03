package com.chatbetter.auth;

import com.chatbetter.tenant.TenantSummary;
import com.chatbetter.user.UserSummary;

public record MeResponse(UserSummary user, TenantSummary tenant) {
}
