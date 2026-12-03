package com.chatbetter.ai;

import com.chatbetter.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final AiClient aiClient;
    private final AppProperties.Ai config;

    public EmbeddingService(AiClient aiClient, AppProperties properties) {
        this.aiClient = aiClient;
        this.config = properties.getAi();
    }

    public boolean isAvailable() {
        return aiClient.isEnabled();
    }

    /**
     * Returns one vector per input, with null entries for batches that failed.
     * Ingestion deliberately degrades to lexical retrieval instead of failing
     * the whole document when the embedding model is temporarily unavailable.
     */
    public List<float[]> embedSafely(List<String> inputs) {
        List<float[]> result = new ArrayList<>(inputs.size());
        if (!aiClient.isEnabled() || inputs.isEmpty()) {
            inputs.forEach(ignored -> result.add(null));
            return result;
        }
        int batchSize = Math.max(1, config.getEmbeddingBatchSize());
        boolean warned = false;
        for (int start = 0; start < inputs.size(); start += batchSize) {
            int end = Math.min(start + batchSize, inputs.size());
            List<String> batch = inputs.subList(start, end);
            try {
                List<float[]> vectors = aiClient.embed(batch);
                if (vectors.size() != batch.size()) {
                    throw new AiException("Embedding count mismatch");
                }
                result.addAll(vectors);
            } catch (Exception e) {
                if (!warned) {
                    log.warn("Embedding unavailable; chunks will use lexical retrieval only: {}", e.getMessage());
                    warned = true;
                }
                for (int i = 0; i < batch.size(); i++) {
                    result.add(null);
                }
            }
        }
        return result;
    }

    public float[] embedQuery(String text) {
        if (!aiClient.isEnabled()) {
            return null;
        }
        try {
            List<float[]> vectors = aiClient.embed(List.of(text));
            return vectors.isEmpty() ? null : vectors.get(0);
        } catch (Exception e) {
            log.warn("Query embedding failed; falling back to lexical retrieval: {}", e.getMessage());
            return null;
        }
    }
}
