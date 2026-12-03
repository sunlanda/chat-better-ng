package com.chatbetter.tenant;

public record TenantSettingsResponse(
        TenantSummary tenant,
        WidgetSettings widget,
        AiInfo ai
) {
    public record AiInfo(String chatModel, String embeddingModel, boolean enabled) {
    }
}
