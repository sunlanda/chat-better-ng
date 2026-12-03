package com.chatbetter.knowledge;

import java.util.UUID;

public record ChapterResponse(UUID id, int ordinal, String title, String summary) {

    public static ChapterResponse from(DocumentChapter chapter) {
        return new ChapterResponse(chapter.getId(), chapter.getOrdinal(), chapter.getTitle(), chapter.getSummary());
    }
}
