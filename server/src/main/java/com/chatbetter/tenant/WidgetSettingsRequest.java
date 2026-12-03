package com.chatbetter.tenant;

import com.chatbetter.knowledge.WidgetPosition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record WidgetSettingsRequest(
        @NotBlank(message = "请输入挂件标题")
        @Size(max = 120, message = "标题不能超过 120 个字符")
        String title,

        @NotBlank(message = "请输入欢迎语")
        @Size(max = 1000, message = "欢迎语不能超过 1000 个字符")
        String welcomeMessage,

        @NotBlank(message = "请选择主题色")
        @Pattern(regexp = "^#[0-9a-fA-F]{6}$", message = "主题色必须是 #RRGGBB 格式")
        String primaryColor,

        @NotNull(message = "请选择挂件位置")
        WidgetPosition position,

        @Size(max = 50, message = "最多配置 50 个来源域名")
        List<@Size(max = 255, message = "来源域名过长") String> allowedOrigins
) {
}
