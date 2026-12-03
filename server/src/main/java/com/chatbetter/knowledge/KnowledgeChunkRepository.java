package com.chatbetter.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface KnowledgeChunkRepository extends JpaRepository<KnowledgeChunk, UUID> {

    void deleteByDocumentId(UUID documentId);

    long countByDocumentId(UUID documentId);
}
