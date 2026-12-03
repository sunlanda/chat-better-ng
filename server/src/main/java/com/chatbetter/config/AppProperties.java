package com.chatbetter.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String publicBaseUrl = "http://localhost:8080";
    private Security security = new Security();
    private Storage storage = new Storage();
    private Ai ai = new Ai();
    private Rag rag = new Rag();
    private RateLimit rateLimit = new RateLimit();
    private Ingestion ingestion = new Ingestion();
    private Seed seed = new Seed();
    private Platform platform = new Platform();

    @Getter
    @Setter
    public static class Security {
        private String jwtSecret = "dev-only-change-this-secret-0123456789abcdef0123456789abcdef";
        private Duration jwtTtl = Duration.ofHours(12);
        private boolean embedOriginEnforcement = true;
        private boolean exposeSwagger = false;
    }

    @Getter
    @Setter
    public static class Storage {
        private String type = "minio";
        private Minio minio = new Minio();
        private Local local = new Local();

        @Getter
        @Setter
        public static class Minio {
            private String endpoint = "http://localhost:9000";
            private String accessKey = "minioadmin";
            private String secretKey = "minioadmin";
            private String bucket = "chatbetter";
            private String region = "us-east-1";
        }

        @Getter
        @Setter
        public static class Local {
            private String directory = "./data/uploads";
        }
    }

    @Getter
    @Setter
    public static class Ai {
        private boolean enabled = true;
        private String baseUrl = "http://localhost:11434/v1";
        private String apiKey = "ollama";
        private String chatModel = "qwen2.5:1.5b-instruct";
        private String embeddingModel = "bge-m3";
        private int embeddingDimension = 1024;
        private Duration requestTimeout = Duration.ofSeconds(120);
        private Duration connectTimeout = Duration.ofSeconds(10);
        private double temperature = 0.2;
        private int maxAnswerTokens = 900;
        private int maxSummaryTokens = 220;
        private boolean summaryEnabled = true;
        private int maxChaptersToSummarize = 40;
        private int embeddingBatchSize = 16;
    }

    @Getter
    @Setter
    public static class Rag {
        private int chunkSize = 900;
        private int chunkOverlap = 120;
        private int maxChunksPerDocument = 400;
        private int maxExtractedChars = 2_000_000;
        private int retrievalTopK = 6;
        private int candidateLimit = 18;
        private double minVectorScore = 0.20;
        private double minLexicalScore = 0.06;
        private int maxHistoryMessages = 8;
    }

    @Getter
    @Setter
    public static class RateLimit {
        private boolean enabled = true;
        private int chatPerMinute = 30;
        private int chatBurst = 8;
        private int loginPerMinute = 12;
        private int loginBurst = 4;
    }

    @Getter
    @Setter
    public static class Ingestion {
        private int concurrency = 2;
        private int queueCapacity = 50;
    }

    @Getter
    @Setter
    public static class Platform {
        /**
         * Optional bootstrap key for POST /api/v1/platform/tenants. When blank,
         * tenant provisioning over HTTP is disabled.
         */
        private String adminKey = "";
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean enabled = true;
        private String tenantSlug = "demo";
        private String tenantName = "Demo Workspace";
        private String adminEmail = "admin@demo.local";
        private String adminPassword = "ChangeMe123!";
        private String adminDisplayName = "Demo Admin";
        private String publicKey = "pk_demo_local_dev";
    }
}
