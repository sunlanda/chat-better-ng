package com.chatbetter.knowledge.ingest;

import com.chatbetter.ai.AiClient;
import com.chatbetter.ai.AiException;
import com.chatbetter.config.AppProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KnowledgeEnricherTest {

    private final AppProperties properties = new AppProperties();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void derivesTitleFromFileName() {
        KnowledgeEnricher enricher = enricher(mock(AiClient.class));

        assertThat(enricher.titleFromFileName("产品使用手册_v2.pdf")).isEqualTo("产品使用手册 v2");
        assertThat(enricher.titleFromFileName("C:\\docs\\install guide.docx")).isEqualTo("install guide");
        assertThat(enricher.titleFromFileName(null)).isEqualTo("未命名文档");
    }

    @Test
    void buildsExtractiveSummaryAndCutsAtSentenceBoundary() {
        KnowledgeEnricher enricher = enricher(mock(AiClient.class));
        String text = "第一句话介绍产品的核心功能与适用场景。"
                + "第二句话详细说明安装步骤和注意事项。"
                + "第三句话解释售后政策、保修期限与退换货流程。"
                + "第四句话补充常见问题与联系客服的方式。";

        String summary = enricher.extractiveSummary(text, 60);

        assertThat(text.length()).isGreaterThan(60);
        assertThat(summary).startsWith("第一句话介绍产品");
        assertThat(summary).endsWith("…");
        assertThat(summary.length()).isLessThanOrEqualTo(62);
    }

    @Test
    void fallsBackToHeuristicsWhenAiIsDisabled() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(false);
        KnowledgeEnricher enricher = enricher(ai);

        List<ChapterDraft> chapters = List.of(
                new ChapterDraft(1, "安装步骤", "首先连接电源，然后使用网线连接路由器。"),
                new ChapterDraft(2, "网络配置", "在管理页面填写 Wi-Fi 名称与密码。")
        );
        KnowledgeEnricher.DocumentMeta meta = enricher.enrichDocument("安装手册.pdf", chapters);

        assertThat(meta.title()).isEqualTo("安装手册");
        assertThat(meta.category()).isEqualTo("操作手册");
        assertThat(meta.summary()).isNotBlank();

        List<String> summaries = enricher.summarizeChapters(chapters);
        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0)).contains("电源");
        assertThat(summaries.get(1)).contains("Wi-Fi");
    }

    @Test
    void parsesJsonFromAiAndIgnoresMarkdownFences() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(true);
        when(ai.complete(anyList(), anyInt())).thenReturn("""
                ```json
                {"title":"智能门锁用户手册","category":"操作手册","summary":"介绍门锁的安装、配网和日常使用。"}
                ```
                """);
        KnowledgeEnricher enricher = enricher(ai);

        KnowledgeEnricher.DocumentMeta meta = enricher.enrichDocument("lock.pdf",
                List.of(new ChapterDraft(1, "安装", "安装门锁并配网。")));

        assertThat(meta.title()).isEqualTo("智能门锁用户手册");
        assertThat(meta.category()).isEqualTo("操作手册");
        assertThat(meta.summary()).contains("配网");
    }

    @Test
    void ignoresUnknownCategoriesReturnedByTheModel() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(true);
        when(ai.complete(anyList(), anyInt())).thenReturn(
                "{\"title\":\"手册\",\"category\":\"随便编的分类\",\"summary\":\"摘要。\"}");
        KnowledgeEnricher enricher = enricher(ai);

        KnowledgeEnricher.DocumentMeta meta = enricher.enrichDocument("安装手册.pdf",
                List.of(new ChapterDraft(1, "安装", "连接电源。")));

        assertThat(meta.category()).isEqualTo("操作手册");
    }

    @Test
    void fallsBackWhenTheModelReturnsMalformedJson() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(true);
        when(ai.complete(anyList(), anyInt())).thenReturn("这不是 JSON");
        KnowledgeEnricher enricher = enricher(ai);

        KnowledgeEnricher.DocumentMeta meta = enricher.enrichDocument("售后政策.pdf",
                List.of(new ChapterDraft(1, "退货", "支持七天无理由退货。")));

        assertThat(meta.title()).isEqualTo("售后政策");
        assertThat(meta.summary()).isNotBlank();
    }

    @Test
    void chapterSummariesDoNotFailTheWholeDocumentOnAiErrors() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(true);
        when(ai.complete(anyList(), anyInt())).thenThrow(new AiException("model offline"));
        KnowledgeEnricher enricher = enricher(ai);

        List<String> summaries = enricher.summarizeChapters(List.of(
                new ChapterDraft(1, "安装", "连接电源并配网。"),
                new ChapterDraft(2, "售后", "一年保修。")
        ));

        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0)).contains("电源");
        assertThat(summaries.get(1)).contains("保修");
    }

    @Test
    void stripsSummaryLabelsFromModelOutput() {
        AiClient ai = mock(AiClient.class);
        when(ai.isEnabled()).thenReturn(true);
        when(ai.complete(anyList(), anyInt())).thenReturn("摘要：本章介绍安装流程与注意事项。");
        KnowledgeEnricher enricher = enricher(ai);

        List<String> summaries = enricher.summarizeChapters(List.of(
                new ChapterDraft(1, "安装流程", "拆下旧锁，安装新锁体并固定。")
        ));

        assertThat(summaries).hasSize(1);
        assertThat(summaries.get(0)).isEqualTo("本章介绍安装流程与注意事项。");
    }

    private KnowledgeEnricher enricher(AiClient ai) {
        return new KnowledgeEnricher(ai, properties, objectMapper);
    }
}
