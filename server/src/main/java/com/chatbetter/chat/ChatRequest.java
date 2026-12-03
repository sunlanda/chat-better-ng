package com.chatbetter.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank(message = "问题不能为空")
        @Size(max = 2000, message = "问题不能超过 2000 个字符")
        String message,

        @Size(max = 64, message = "会话 ID 不合法")
        String sessionId,

        @Size(max = 80, message = "访客 ID 不合法")
        String visitorId
) {
}
