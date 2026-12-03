package com.chatbetter.tenant;

import com.chatbetter.knowledge.WidgetPosition;

import java.util.List;

public record WidgetSettings(
        String title,
        String welcomeMessage,
        String primaryColor,
        WidgetPosition position,
        List<String> allowedOrigins
) {
    public static WidgetSettings from(Tenant tenant) {
        return new WidgetSettings(
                tenant.getWidgetTitle(),
                tenant.getWelcomeMessage(),
                tenant.getPrimaryColor(),
                tenant.getWidgetPosition(),
                List.copyOf(tenant.getAllowedOrigins())
        );
    }
}
