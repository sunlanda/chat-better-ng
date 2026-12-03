package com.chatbetter.ai;

import com.chatbetter.config.AppProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiCompatibleAiClientTest {

    private HttpServer server;
    private OpenAiCompatibleAiClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", this::chat);
        server.createContext("/v1/embeddings", this::embeddings);
        server.start();

        AppProperties properties = new AppProperties();
        AppProperties.Ai ai = properties.getAi();
        ai.setEnabled(true);
        ai.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        ai.setApiKey("");
        ai.setChatModel("test-chat");
        ai.setEmbeddingModel("test-embedding");
        ai.setEmbeddingDimension(8);
        ai.setRequestTimeout(java.time.Duration.ofSeconds(10));
        ai.setConnectTimeout(java.time.Duration.ofSeconds(5));
        client = new OpenAiCompatibleAiClient(properties, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void completesAndStreamsOpenAiCompatibleResponses() {
        String complete = client.complete(List.of(ChatTurn.user("hello")), 100);
        assertThat(complete).isEqualTo("完整回答");

        List<String> deltas = new ArrayList<>();
        client.stream(List.of(ChatTurn.user("hello")), deltas::add);
        assertThat(deltas).containsExactly("你", "好");
    }

    @Test
    void parsesEmbeddingVectors() {
        List<float[]> vectors = client.embed(List.of("one", "two"));
        assertThat(vectors).hasSize(2);
        assertThat(vectors.get(0)).hasSize(8);
        assertThat(vectors.get(0)[0]).isEqualTo(0.25f);
    }

    private void chat(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (body.contains("\"stream\":true")) {
            String payload = """
                    data: {"choices":[{"delta":{"content":"你"}}]}

                    data: {"choices":[{"delta":{"content":"好"}}]}

                    data: [DONE]

                    """;
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(bytes);
        } else {
            byte[] bytes = "{\"choices\":[{\"message\":{\"content\":\"完整回答\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private void embeddings(HttpExchange exchange) throws IOException {
        String vector = "[" + "0.25,".repeat(7) + "0.25]";
        String json = "{\"data\":[{\"embedding\":" + vector + "},{\"embedding\":" + vector + "}]}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
