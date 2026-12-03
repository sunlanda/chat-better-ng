package com.chatbetter.platform;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PlatformTenantRequest(
        @NotBlank(message = "请输入租户 Slug")
        @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,62}[a-z0-9]$",
                message = "Slug 只能包含小写字母、数字和连字符，长度 3-64")
        String slug,

        @NotBlank(message = "请输入租户名称")
        @Size(max = 160, message = "租户名称过长")
        String name,

        @NotBlank(message = "请输入管理员邮箱")
        @Email(message = "管理员邮箱格式不正确")
        @Size(max = 255)
        String adminEmail,

        @NotBlank(message = "请输入管理员密码")
        @Size(min = 10, max = 200, message = "管理员密码至少 10 个字符")
        String adminPassword,

        @Size(max = 120, message = "管理员名称过长")
        String adminDisplayName
) {
}
