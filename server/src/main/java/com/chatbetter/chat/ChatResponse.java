package com.chatbetter.chat;

import java.util.List;
import java.util.UUID;

public record ChatResponse(
        UUID sessionId,
        UUID messageId,
        String answer,
        List<SourceResponse> sources
) {
}
