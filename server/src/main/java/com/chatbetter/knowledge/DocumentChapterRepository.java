package com.chatbetter.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DocumentChapterRepository extends JpaRepository<DocumentChapter, UUID> {

    List<DocumentChapter> findByDocumentIdOrderByOrdinalAsc(UUID documentId);

    void deleteByDocumentId(UUID documentId);
}
