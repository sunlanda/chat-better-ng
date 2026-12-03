package com.chatbetter.tenant;

import com.chatbetter.common.StringListConverter;
import com.chatbetter.knowledge.WidgetPosition;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "tenants")
@Getter
@Setter
@NoArgsConstructor
public class Tenant {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, unique = true, length = 64)
    private String slug;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "public_key", nullable = false, unique = true, length = 80)
    private String publicKey;

    @Convert(converter = StringListConverter.class)
    @Column(name = "allowed_origins", nullable = false, columnDefinition = "text")
    private List<String> allowedOrigins = new ArrayList<>();

    @Column(name = "widget_title", nullable = false, length = 120)
    private String widgetTitle = "AI Assistant";

    @Column(name = "welcome_message", nullable = false, length = 1000)
    private String welcomeMessage = "你好！有什么可以帮你？";

    @Column(name = "primary_color", nullable = false, length = 9)
    private String primaryColor = "#4f46e5";

    @Enumerated(EnumType.STRING)
    @Column(name = "widget_position", nullable = false, length = 24)
    private WidgetPosition widgetPosition = WidgetPosition.BOTTOM_RIGHT;

    @Column(nullable = false, length = 16)
    private String locale = "zh-CN";

    @Column(nullable = false)
    private boolean enabled = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
