package com.chatbetter.knowledge;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record LearnRequest(
        @NotEmpty(message = "请选择需要学习的文档")
        @Size(max = 50, message = "单次最多学习 50 个文档")
        List<@NotNull(message = "文档 ID 不能为空") UUID> documentIds
) {
}
