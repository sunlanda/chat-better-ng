package com.chatbetter;

import com.chatbetter.auth.LoginRequest;
import com.chatbetter.auth.LoginResponse;
import com.chatbetter.chat.ChatRequest;
import com.chatbetter.chat.ChatResponse;
import com.chatbetter.knowledge.DocumentDetailResponse;
import com.chatbetter.knowledge.DocumentResponse;
import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.JobResponse;
import com.chatbetter.knowledge.JobStatus;
import com.chatbetter.knowledge.LearnRequest;
import com.chatbetter.knowledge.LearnResponse;
import com.chatbetter.knowledge.UploadResponse;
import com.chatbetter.tenant.TenantService;
import com.chatbetter.tenant.TenantSettingsResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.main.web-application-type=servlet",
                "app.seed.enabled=true",
                "app.ai.enabled=false",
                "app.platform.admin-key=test-platform-key",
                "spring.datasource.url=jdbc:h2:mem:chatbetter-smoke;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "app.storage.local.directory=${java.io.tmpdir}/chatbetter-smoke-uploads"
        }
)
@ActiveProfiles("test")
class ApiSmokeTest {

    @Autowired
    private TestRestTemplate rest;

    @LocalServerPort
    private int port;

    @Test
    void adminConsoleAssetsAreServed() {
        ResponseEntity<String> page = rest.getForEntity("/admin/index.html", String.class);
        assertThat(page.getStatusCode().value()).isEqualTo(200);
        assertThat(page.getBody()).contains("chatBetterAdmin").contains("管理控制台");
    }

    @Test
    void platformCanProvisionAndLoginNewTenant() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Platform-Key", "test-platform-key");
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("slug", "acme-smoke");
        body.put("name", "Acme Smoke");
        body.put("adminEmail", "owner@acme-smoke.example");
        body.put("adminPassword", "AcmePassword123!");
        body.put("adminDisplayName", "Acme Owner");
        ResponseEntity<java.util.Map> created = rest.postForEntity("/api/v1/platform/tenants",
                new HttpEntity<>(body, headers), java.util.Map.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getBody()).isNotNull();

        LoginResponse login = rest.postForObject("/api/v1/auth/login",
                new LoginRequest("acme-smoke", "owner@acme-smoke.example", "AcmePassword123!"),
                LoginResponse.class);
        assertThat(login).isNotNull();
        assertThat(login.tenant().slug()).isEqualTo("acme-smoke");
        assertThat(login.user().role().name()).isEqualTo("OWNER");
    }

    @Test
    void publicStreamSendsSseEventsWithCors() throws Exception {
        String body = "{\"message\":\"安装步骤是什么？\",\"visitorId\":\"visitor-sse-1234\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/api/v1/public/embed/pk_demo_local_dev/chat/stream"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Origin", "http://example.com")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<java.io.InputStream> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains("http://example.com");
        String stream;
        try (java.io.InputStream input = response.body()) {
            stream = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(stream).contains("event:meta").contains("event:delta").contains("event:done");
    }

    @Test
    void adminCanLoginUploadLearnAndChat() {
        LoginResponse login = rest.postForObject("/api/v1/auth/login",
                new LoginRequest("demo", "admin@demo.local", "ChangeMe123!"), LoginResponse.class);
        assertThat(login).isNotNull();
        assertThat(login.token()).isNotBlank();

        HttpHeaders auth = new HttpHeaders();
        auth.setBearerAuth(login.token());

        TenantSettingsResponse settings = rest.exchange("/api/v1/settings", HttpMethod.GET,
                new HttpEntity<>(auth), TenantSettingsResponse.class).getBody();
        assertThat(settings).isNotNull();
        assertThat(settings.tenant().publicKey()).isNotBlank();

        TenantService.PublicWidgetConfig publicConfig = rest.getForObject(
                "/api/v1/public/embed/" + settings.tenant().publicKey() + "/config",
                TenantService.PublicWidgetConfig.class);
        assertThat(publicConfig).isNotNull();
        assertThat(publicConfig.tenantName()).isNotBlank();

        String content = """
                安装说明
                第一步，将设备连接到电源。
                第二步，使用网线连接路由器，等待指示灯常亮。
                售后政策：产品支持七天无理由退货，并提供一年保修。
                """;
        ByteArrayResource file = new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "installation.txt";
            }
        };
        HttpHeaders multipart = new HttpHeaders();
        multipart.setBearerAuth(login.token());
        multipart.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("files", file);
        ResponseEntity<UploadResponse> uploaded = rest.postForEntity("/api/v1/documents",
                new HttpEntity<>(form, multipart), UploadResponse.class);
        assertThat(uploaded.getStatusCode().value()).isEqualTo(201);
        assertThat(uploaded.getBody()).isNotNull();
        assertThat(uploaded.getBody().documents()).hasSize(1);
        DocumentResponse document = uploaded.getBody().documents().get(0);

        HttpHeaders json = new HttpHeaders();
        json.setBearerAuth(login.token());
        json.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<LearnResponse> learned = rest.postForEntity("/api/v1/documents/learn",
                new HttpEntity<>(new LearnRequest(List.of(document.id())), json), LearnResponse.class);
        assertThat(learned.getStatusCode().value()).isEqualTo(202);
        assertThat(learned.getBody()).isNotNull();

        JobResponse job = awaitJob(learned.getBody().jobId(), login.token());
        assertThat(job.status()).isIn(JobStatus.COMPLETED, JobStatus.PARTIAL);
        assertThat(job.processed()).isEqualTo(1);

        DocumentDetailResponse detailResponse = rest.exchange("/api/v1/documents/" + document.id(), HttpMethod.GET,
                new HttpEntity<>(auth), DocumentDetailResponse.class).getBody();
        assertThat(detailResponse).isNotNull();
        DocumentResponse detail = detailResponse.document();
        assertThat(detail.status()).isEqualTo(DocumentStatus.READY);
        assertThat(detail.chapterCount()).isGreaterThan(0);
        assertThat(detail.chunkCount()).isGreaterThan(0);

        ResponseEntity<String> allDocuments = rest.exchange(
                "/api/v1/documents?page=0&size=20",
                HttpMethod.GET, new HttpEntity<>(auth), String.class);
        assertThat(allDocuments.getStatusCode().value()).isEqualTo(200);
        assertThat(allDocuments.getBody()).contains("installation.txt").contains("\"total\":1");

        ResponseEntity<String> list = rest.exchange(
                "/api/v1/documents?page=0&size=20&status=READY&q=installation",
                HttpMethod.GET, new HttpEntity<>(auth), String.class);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        assertThat(list.getBody()).contains("installation.txt").contains("\"total\":1");

        ChatResponse chat = rest.postForObject(
                "/api/v1/public/embed/" + settings.tenant().publicKey() + "/chat",
                new ChatRequest("如何安装设备？", null, "visitor-smoke-1234"), ChatResponse.class);
        assertThat(chat).isNotNull();
        assertThat(chat.answer()).isNotBlank();
        assertThat(chat.sessionId()).isNotNull();
    }

    private JobResponse awaitJob(java.util.UUID jobId, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            JobResponse job = rest.exchange("/api/v1/jobs/" + jobId, HttpMethod.GET,
                    new HttpEntity<>(headers), JobResponse.class).getBody();
            if (job != null && job.status().isTerminal()) {
                return job;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("Ingestion job did not finish in time");
    }
}
