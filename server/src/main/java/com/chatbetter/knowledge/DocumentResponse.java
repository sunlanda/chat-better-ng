package com.chatbetter.knowledge;

import java.time.Instant;
import java.util.UUID;

public record DocumentResponse(
        UUID id,
        String fileName,
        String contentType,
        long sizeBytes,
        DocumentStatus status,
        String title,
        String category,
        String summary,
        int chapterCount,
        int chunkCount,
        String errorMessage,
        Instant createdAt,
        Instant learnedAt
) {

    public static DocumentResponse from(KnowledgeDocument document) {
        return new DocumentResponse(
                document.getId(),
                document.getFileName(),
                document.getContentType(),
                document.getSizeBytes(),
                document.getStatus(),
                document.getTitle(),
                document.getCategory(),
                document.getSummary(),
                document.getChapterCount(),
                document.getChunkCount(),
                document.getErrorMessage(),
                document.getCreatedAt(),
                document.getLearnedAt()
        );
    }
}
