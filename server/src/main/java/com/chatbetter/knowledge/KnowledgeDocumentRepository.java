package com.chatbetter.knowledge;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {

    /**
     * Listing without a search term. Keeping this as a separate query avoids
     * passing an untyped NULL into lower()/concat(), which PostgreSQL rejects
     * with "function lower(bytea) does not exist".
     */
    @Query("""
            select d from KnowledgeDocument d
            where (:status is null or d.status = :status)
            """)
    Page<KnowledgeDocument> searchWithoutTerm(@Param("status") DocumentStatus status, Pageable pageable);

    @Query("""
            select d from KnowledgeDocument d
            where (:status is null or d.status = :status)
              and (lower(d.fileName) like lower(concat('%', :q, '%'))
                   or lower(coalesce(d.title, '')) like lower(concat('%', :q, '%'))
                   or lower(coalesce(d.category, '')) like lower(concat('%', :q, '%')))
            """)
    Page<KnowledgeDocument> search(@Param("status") DocumentStatus status,
                                   @Param("q") String q,
                                   Pageable pageable);

    List<KnowledgeDocument> findAllByIdIn(Collection<UUID> ids);

    List<KnowledgeDocument> findByStatus(DocumentStatus status);

    long countByStatus(DocumentStatus status);
}
