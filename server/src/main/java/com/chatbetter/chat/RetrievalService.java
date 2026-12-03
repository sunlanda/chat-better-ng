package com.chatbetter.chat;

import com.chatbetter.ai.EmbeddingService;
import com.chatbetter.ai.VectorUtils;
import com.chatbetter.config.AppProperties;
import com.chatbetter.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    private static final String SELECT_COLUMNS = """
            SELECT c.id, c.document_id, c.content, c.page_number,
                   coalesce(d.title, d.file_name) AS document_title,
                   ch.title AS chapter_title,
            """;

    private static final String JOINS = """
            FROM knowledge_chunks c
            JOIN knowledge_documents d
              ON d.id = c.document_id AND d.tenant_id = c.tenant_id
            LEFT JOIN document_chapters ch
              ON ch.id = c.chapter_id AND ch.tenant_id = c.tenant_id
            WHERE c.tenant_id = ?
              AND d.status = 'READY'
            """;

    private final JdbcTemplate jdbcTemplate;
    private final EmbeddingService embeddingService;
    private final AppProperties.Rag config;

    public RetrievalService(JdbcTemplate jdbcTemplate, EmbeddingService embeddingService, AppProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.embeddingService = embeddingService;
        this.config = properties.getRag();
    }

    public List<RetrievedChunk> retrieve(UUID tenantId, String query) {
        TenantContext.require();
        String searchQuery = query.length() > 2_000 ? query.substring(0, 2_000) : query;
        int candidateLimit = Math.max(config.getRetrievalTopK(), config.getCandidateLimit());

        List<Candidate> vectorCandidates = vectorSearch(tenantId, searchQuery, candidateLimit);
        List<Candidate> lexicalCandidates = lexicalSearch(tenantId, searchQuery, candidateLimit);

        Map<UUID, MutableCandidate> merged = new HashMap<>();
        for (int i = 0; i < vectorCandidates.size(); i++) {
            Candidate candidate = vectorCandidates.get(i);
            MutableCandidate target = merged.computeIfAbsent(candidate.id(), ignored -> MutableCandidate.from(candidate));
            target.cosine = candidate.score();
            target.vectorRank = i + 1;
        }
        for (int i = 0; i < lexicalCandidates.size(); i++) {
            Candidate candidate = lexicalCandidates.get(i);
            MutableCandidate target = merged.computeIfAbsent(candidate.id(), ignored -> MutableCandidate.from(candidate));
            target.lexical = candidate.score();
            target.lexicalRank = i + 1;
        }
        if (merged.isEmpty()) {
            return List.of();
        }
        List<MutableCandidate> ranked = new ArrayList<>(merged.values());
        for (MutableCandidate candidate : ranked) {
            double rrf = 0;
            if (candidate.vectorRank > 0) {
                rrf += 0.75 / (60.0 + candidate.vectorRank);
            }
            if (candidate.lexicalRank > 0) {
                rrf += 0.25 / (60.0 + candidate.lexicalRank);
            }
            candidate.fused = rrf;
        }
        ranked.sort(Comparator.comparingDouble((MutableCandidate c) -> c.fused).reversed());

        Map<UUID, RetrievedChunk> result = new LinkedHashMap<>();
        for (MutableCandidate candidate : ranked) {
            if (result.size() >= config.getRetrievalTopK()) {
                break;
            }
            double displayScore = Math.max(candidate.cosine, candidate.lexical);
            result.putIfAbsent(candidate.id, new RetrievedChunk(
                    candidate.id,
                    candidate.documentId,
                    candidate.documentTitle,
                    candidate.chapterTitle,
                    candidate.pageNumber,
                    candidate.content,
                    Math.max(0, Math.min(1, displayScore))
            ));
        }
        log.debug("Retrieved {} chunks for tenant {} (vector={}, lexical={})",
                result.size(), tenantId, vectorCandidates.size(), lexicalCandidates.size());
        return new ArrayList<>(result.values());
    }

    private List<Candidate> vectorSearch(UUID tenantId, String query, int limit) {
        float[] embedding = embeddingService.embedQuery(query);
        if (embedding == null) {
            return List.of();
        }
        String vector = VectorUtils.toPgVector(embedding);
        String sql = SELECT_COLUMNS + """
                    1 - (c.embedding <=> CAST(? AS vector)) AS score
                """ + JOINS + """
                      AND c.embedding IS NOT NULL
                    ORDER BY c.embedding <=> CAST(? AS vector)
                    LIMIT ?
                """;
        try {
            return jdbcTemplate.query(sql, (rs, rowNum) -> mapCandidate(rs, rs.getDouble("score")),
                    vector, tenantId, vector, limit)
                    .stream()
                    .filter(candidate -> candidate.score() >= config.getMinVectorScore())
                    .toList();
        } catch (Exception e) {
            log.warn("Vector retrieval failed, continuing with lexical retrieval: {}", e.getMessage());
            return List.of();
        }
    }

    private List<Candidate> lexicalSearch(UUID tenantId, String query, int limit) {
        String sql = SELECT_COLUMNS + """
                    word_similarity(?, c.content) AS score
                """ + JOINS + """
                    AND word_similarity(?, c.content) >= ?
                    ORDER BY score DESC
                    LIMIT ?
                """;
        try {
            return jdbcTemplate.query(sql, (rs, rowNum) -> mapCandidate(rs, rs.getDouble("score")),
                    query, tenantId, query, config.getMinLexicalScore(), limit);
        } catch (Exception e) {
            log.warn("Lexical retrieval failed: {}", e.getMessage());
            return List.of();
        }
    }

    private Candidate mapCandidate(java.sql.ResultSet rs, double score) throws java.sql.SQLException {
        return new Candidate(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("document_id")),
                rs.getString("document_title"),
                rs.getString("chapter_title"),
                (Integer) rs.getObject("page_number"),
                rs.getString("content"),
                score
        );
    }

    private record Candidate(
            UUID id,
            UUID documentId,
            String documentTitle,
            String chapterTitle,
            Integer pageNumber,
            String content,
            double score
    ) {
    }

    private static final class MutableCandidate {
        private final UUID id;
        private final UUID documentId;
        private final String documentTitle;
        private final String chapterTitle;
        private final Integer pageNumber;
        private final String content;
        private double cosine = 0;
        private double lexical = 0;
        private int vectorRank = 0;
        private int lexicalRank = 0;
        private double fused = 0;

        private MutableCandidate(UUID id, UUID documentId, String documentTitle, String chapterTitle,
                                 Integer pageNumber, String content) {
            this.id = id;
            this.documentId = documentId;
            this.documentTitle = documentTitle;
            this.chapterTitle = chapterTitle;
            this.pageNumber = pageNumber;
            this.content = content;
        }

        private static MutableCandidate from(Candidate candidate) {
            return new MutableCandidate(candidate.id(), candidate.documentId(), candidate.documentTitle(),
                    candidate.chapterTitle(), candidate.pageNumber(), candidate.content());
        }
    }
}
