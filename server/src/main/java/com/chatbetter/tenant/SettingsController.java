package com.chatbetter.tenant;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {

    private final TenantService tenantService;

    public SettingsController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @GetMapping
    public TenantSettingsResponse get() {
        return tenantService.settings();
    }

    @PutMapping("/widget")
    public Map<String, WidgetSettings> update(@Valid @RequestBody WidgetSettingsRequest request) {
        return Map.of("widget", tenantService.updateWidget(request));
    }

    @PostMapping("/public-key/rotate")
    public Map<String, String> rotate() {
        return Map.of("publicKey", tenantService.rotatePublicKey());
    }
}
