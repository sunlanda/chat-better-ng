package com.chatbetter.ai;

import com.chatbetter.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Works with any OpenAI-compatible endpoint. Ollama exposes one under /v1,
 * and the same client can talk to vLLM, LM Studio, LocalAI or a hosted API.
 */
@Service
public class OpenAiCompatibleAiClient implements AiClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAiClient.class);
    private static final int MAX_ERROR_CHARS = 1_500;

    private final AppProperties.Ai config;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final URI chatUri;
    private final URI embeddingUri;

    public OpenAiCompatibleAiClient(AppProperties properties, ObjectMapper objectMapper) {
        this.config = properties.getAi();
        this.objectMapper = objectMapper;
        String base = config.getBaseUrl() == null ? "" : config.getBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.chatUri = URI.create(base + "/chat/completions");
        this.embeddingUri = URI.create(base + "/embeddings");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(config.getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public boolean isEnabled() {
        return config.isEnabled() && config.getBaseUrl() != null && !config.getBaseUrl().isBlank();
    }

    @Override
    public List<float[]> embed(List<String> inputs) {
        if (!isEnabled()) {
            throw new AiException("AI is disabled");
        }
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", config.getEmbeddingModel());
        ArrayNode array = body.putArray("input");
        inputs.forEach(array::add);
        JsonNode response = sendJson(embeddingUri, body, config.getRequestTimeout(), true);
        JsonNode data = response.path("data");
        if (!data.isArray() || data.size() != inputs.size()) {
            throw new AiException("Embedding response did not contain " + inputs.size() + " vectors");
        }
        List<float[]> result = new ArrayList<>(data.size());
        for (JsonNode item : data) {
            JsonNode vectorNode = item.path("embedding");
            float[] vector = new float[vectorNode.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) vectorNode.get(i).asDouble();
            }
            if (vector.length != config.getEmbeddingDimension()) {
                throw new AiException("Embedding dimension mismatch: expected "
                        + config.getEmbeddingDimension() + " but model " + config.getEmbeddingModel()
                        + " returned " + vector.length + ". Update the pgvector schema or the model.");
            }
            result.add(vector);
        }
        return result;
    }

    @Override
    public String complete(List<ChatTurn> messages, int maxTokens) {
        if (!isEnabled()) {
            throw new AiException("AI is disabled");
        }
        ObjectNode body = chatBody(messages, maxTokens, false);
        JsonNode response = sendJson(chatUri, body, config.getRequestTimeout(), true);
        String content = response.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new AiException("AI returned an empty completion");
        }
        return content.strip();
    }

    @Override
    public void stream(List<ChatTurn> messages, Consumer<String> onDelta) {
        if (!isEnabled()) {
            throw new AiException("AI is disabled");
        }
        ObjectNode body = chatBody(messages, config.getMaxAnswerTokens(), true);
        HttpRequest request = request(chatUri, body, config.getRequestTimeout().plusSeconds(60));
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new AiException("AI request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("AI request interrupted", e);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String error = readBody(response.body());
            throw new AiException("AI provider returned HTTP " + response.statusCode() + ": " + error);
        }
        boolean emitted = false;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                    continue;
                }
                if (!trimmed.startsWith("data:")) {
                    continue;
                }
                String payload = trimmed.substring(5).strip();
                if ("[DONE]".equals(payload)) {
                    break;
                }
                JsonNode node = objectMapper.readTree(payload);
                JsonNode delta = node.path("choices").path(0).path("delta").path("content");
                if (delta.isMissingNode() || delta.isNull()) {
                    delta = node.path("choices").path(0).path("message").path("content");
                }
                if (delta.isTextual() && !delta.asText().isEmpty()) {
                    emitted = true;
                    onDelta.accept(delta.asText());
                }
            }
        } catch (IOException e) {
            throw new AiException("AI stream failed: " + e.getMessage(), e);
        }
        if (!emitted) {
            throw new AiException("AI stream produced no content");
        }
    }

    private ObjectNode chatBody(List<ChatTurn> messages, int maxTokens, boolean stream) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", config.getChatModel());
        ArrayNode array = body.putArray("messages");
        for (ChatTurn turn : messages) {
            ObjectNode item = array.addObject();
            item.put("role", turn.role());
            item.put("content", turn.content());
        }
        body.put("temperature", config.getTemperature());
        body.put("max_tokens", maxTokens);
        body.put("stream", stream);
        return body;
    }

    private JsonNode sendJson(URI uri, ObjectNode body, Duration timeout, boolean retry) {
        int attempts = retry ? 2 : 1;
        RuntimeException last = null;
        for (int i = 0; i < attempts; i++) {
            try {
                HttpRequest request = request(uri, body, timeout);
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return objectMapper.readTree(response.body());
                }
                String message = "AI provider returned HTTP " + response.statusCode() + ": " + truncate(response.body());
                if (response.statusCode() < 500) {
                    throw new AiException(message);
                }
                last = new AiException(message);
            } catch (AiException e) {
                throw e;
            } catch (IOException e) {
                last = new AiException("AI request failed: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiException("AI request interrupted", e);
            }
            sleepQuietly(400L * (i + 1));
        }
        throw last == null ? new AiException("AI request failed") : last;
    }

    private HttpRequest request(URI uri, ObjectNode body, Duration timeout) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        String apiKey = config.getApiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        return builder.build();
    }

    private String readBody(InputStream input) {
        try (input) {
            return truncate(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return "";
        }
    }

    private String truncate(String value) {
        if (value == null) {
            return "";
        }
        String compact = value.replaceAll("\\s+", " ").strip();
        return compact.length() > MAX_ERROR_CHARS ? compact.substring(0, MAX_ERROR_CHARS) : compact;
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
