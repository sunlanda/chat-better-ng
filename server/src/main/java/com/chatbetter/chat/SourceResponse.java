package com.chatbetter.chat;

import java.util.UUID;

public record SourceResponse(
        UUID documentId,
        String documentTitle,
        String chapterTitle,
        Integer pageNumber,
        String snippet,
        double score
) {
}
