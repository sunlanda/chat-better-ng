package com.chatbetter.knowledge;

import java.util.List;

public record DocumentDetailResponse(DocumentResponse document, List<ChapterResponse> chapters) {
}
