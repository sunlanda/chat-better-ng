package com.chatbetter.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "请输入租户标识")
        @Size(max = 64, message = "租户标识过长")
        String tenantSlug,

        @NotBlank(message = "请输入邮箱")
        @Email(message = "邮箱格式不正确")
        @Size(max = 255, message = "邮箱过长")
        String email,

        @NotBlank(message = "请输入密码")
        @Size(max = 200, message = "密码过长")
        String password
) {
}
