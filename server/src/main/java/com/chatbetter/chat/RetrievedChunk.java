package com.chatbetter.chat;

import java.util.UUID;

public record RetrievedChunk(
        UUID id,
        UUID documentId,
        String documentTitle,
        String chapterTitle,
        Integer pageNumber,
        String content,
        double score
) {
    public SourceResponse toSource() {
        String snippet = content.replaceAll("\\s+", " ").strip();
        if (snippet.length() > 280) {
            snippet = snippet.substring(0, 280) + "…";
        }
        return new SourceResponse(documentId, documentTitle, chapterTitle, pageNumber, snippet,
                Math.round(score * 1000.0) / 1000.0);
    }
}
