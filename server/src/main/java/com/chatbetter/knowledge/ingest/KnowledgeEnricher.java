package com.chatbetter.knowledge.ingest;

import com.chatbetter.ai.AiClient;
import com.chatbetter.ai.AiException;
import com.chatbetter.ai.ChatTurn;
import com.chatbetter.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class KnowledgeEnricher {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeEnricher.class);
    private static final List<String> CATEGORIES = List.of(
            "产品资料", "操作手册", "常见问题", "售后政策", "销售与价格", "其他"
    );
    private static final List<String> SUMMARY_PREFIXES = List.of(
            "摘要：", "摘要:", "摘 要：", "摘 要:", "总结：", "总结:",
            "本章摘要：", "章节摘要：", "内容摘要：", "概要："
    );
    private static final String DOC_SYSTEM_PROMPT = """
            你是一名企业知识库编辑。请根据用户提供的文档名称和章节片段，输出严格的 JSON（不要 markdown 代码块，不要解释）：
            {"title":"文档标题","category":"分类","summary":"文档摘要"}
            要求：
            1. title 不超过 60 个汉字，准确概括文档主题；
            2. category 必须从以下选项中选择一个：产品资料、操作手册、常见问题、售后政策、销售与价格、其他；
            3. summary 使用中文，120-220 字，说明文档解决什么问题、包含哪些核心内容；
            4. 只能依据给定内容，不要编造。
            """;
    private static final String CHAPTER_SYSTEM_PROMPT = """
            你是一名严谨的技术文档编辑。请根据给定的章节标题与内容，用中文写 1-3 句摘要。
            只概括原文明确表达的信息，不添加原文没有的内容，不使用“本文”“本章”等空泛开头，不超过 180 字。
            直接输出摘要文本，不要 markdown，不要引号。
            """;

    private final AiClient aiClient;
    private final AppProperties.Ai config;
    private final ObjectMapper objectMapper;

    public KnowledgeEnricher(AiClient aiClient, AppProperties properties, ObjectMapper objectMapper) {
        this.aiClient = aiClient;
        this.config = properties.getAi();
        this.objectMapper = objectMapper;
    }

    public DocumentMeta enrichDocument(String fileName, List<ChapterDraft> chapters) {
        String fallbackTitle = titleFromFileName(fileName);
        String fallbackCategory = guessCategory(fileName + " " + textSample(chapters, 2_000));
        String fallbackSummary = extractiveSummary(firstContent(chapters), 220);
        if (fallbackSummary.isBlank()) {
            fallbackSummary = "该文档尚未提取到足够的文本内容。";
        }
        DocumentMeta fallback = new DocumentMeta(fallbackTitle, fallbackCategory, fallbackSummary);
        if (!aiClient.isEnabled() || !config.isSummaryEnabled()) {
            return fallback;
        }
        try {
            String sample = textSample(chapters, 7_000);
            String user = "文档名称：" + fileName + "\n\n章节与内容片段：\n" + sample;
            String raw = aiClient.complete(
                    List.of(ChatTurn.system(DOC_SYSTEM_PROMPT), ChatTurn.user(user)),
                    Math.max(400, config.getMaxSummaryTokens() * 2)
            );
            JsonNode json = parseJsonObject(raw);
            if (json == null) {
                return fallback;
            }
            String title = clean(json.path("title").asText(""), 120);
            String category = clean(json.path("category").asText(""), 60);
            String summary = clean(json.path("summary").asText(""), 600);
            return new DocumentMeta(
                    title.isBlank() ? fallbackTitle : title,
                    CATEGORIES.contains(category) ? category : fallbackCategory,
                    summary.isBlank() ? fallbackSummary : summary
            );
        } catch (Exception e) {
            log.warn("Document enrichment failed, using heuristic metadata: {}", e.getMessage());
            return fallback;
        }
    }

    public List<String> summarizeChapters(List<ChapterDraft> chapters) {
        List<String> summaries = new ArrayList<>(chapters.size());
        int consecutiveFailures = 0;
        int limit = Math.max(0, config.getMaxChaptersToSummarize());
        for (int i = 0; i < chapters.size(); i++) {
            ChapterDraft chapter = chapters.get(i);
            String cleaned = TextChunker.stripPageMarkers(chapter.content()).replace("[[HEADING]]", "").strip();
            if (cleaned.isBlank()) {
                summaries.add("");
                continue;
            }
            if (i >= limit || !aiClient.isEnabled() || !config.isSummaryEnabled() || consecutiveFailures >= 3) {
                summaries.add(extractiveSummary(cleaned, 220));
                continue;
            }
            try {
                String content = cleaned.length() > 5_000 ? cleaned.substring(0, 5_000) : cleaned;
                String summary = aiClient.complete(List.of(
                        ChatTurn.system(CHAPTER_SYSTEM_PROMPT),
                        ChatTurn.user("章节标题：" + chapter.title() + "\n\n章节内容：\n" + content)
                ), config.getMaxSummaryTokens());
                summaries.add(stripSummaryPrefix(clean(summary, 400)));
                consecutiveFailures = 0;
            } catch (AiException e) {
                consecutiveFailures++;
                log.warn("Chapter summary failed for '{}': {}", chapter.title(), e.getMessage());
                summaries.add(extractiveSummary(cleaned, 220));
            }
        }
        return summaries;
    }

    public String extractiveSummary(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String cleaned = TextChunker.stripPageMarkers(text)
                .replace("[[HEADING]]", "")
                .replaceAll("#+\\s*", "")
                .replaceAll("\\s+", " ")
                .strip();
        if (cleaned.isBlank()) {
            return "";
        }
        int limit = Math.min(cleaned.length(), Math.max(60, maxChars));
        int end = limit;
        if (cleaned.length() > limit) {
            int sentence = Math.max(
                    cleaned.lastIndexOf('。', limit),
                    Math.max(cleaned.lastIndexOf('！', limit), cleaned.lastIndexOf('？', limit))
            );
            if (sentence > 40) {
                end = sentence + 1;
            }
        }
        String summary = cleaned.substring(0, end).strip();
        return cleaned.length() > end ? summary + "…" : summary;
    }

    public String titleFromFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "未命名文档";
        }
        String name = fileName.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = name.replace('_', ' ').strip();
        return name.isBlank() ? "未命名文档" : (name.length() > 120 ? name.substring(0, 120) : name);
    }

    private String guessCategory(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (lower.contains("退换") || lower.contains("退货") || lower.contains("保修")
                || lower.contains("售后") || lower.contains("维修") || lower.contains("refund")) {
            return "售后政策";
        }
        if (lower.contains("安装") || lower.contains("操作") || lower.contains("使用说明")
                || lower.contains("手册") || lower.contains("manual") || lower.contains("setup")) {
            return "操作手册";
        }
        if (lower.contains("faq") || lower.contains("常见问题") || lower.contains("问答")) {
            return "常见问题";
        }
        if (lower.contains("价格") || lower.contains("报价") || lower.contains("购买")
                || lower.contains("支付") || lower.contains("pricing")) {
            return "销售与价格";
        }
        if (lower.contains("规格") || lower.contains("参数") || lower.contains("产品")
                || lower.contains("功能") || lower.contains("solution")) {
            return "产品资料";
        }
        return "其他";
    }

    private String textSample(List<ChapterDraft> chapters, int maxChars) {
        StringBuilder builder = new StringBuilder();
        int used = 0;
        for (ChapterDraft chapter : chapters) {
            if (used >= maxChars) {
                break;
            }
            String content = TextChunker.stripPageMarkers(chapter.content()).replace("[[HEADING]]", "").strip();
            int remaining = maxChars - used;
            String snippet = content.length() > Math.min(1_200, remaining)
                    ? content.substring(0, Math.min(1_200, remaining))
                    : content;
            builder.append("【").append(chapter.title()).append("】\n").append(snippet).append("\n\n");
            used += snippet.length() + chapter.title().length() + 4;
        }
        return builder.toString();
    }

    private String firstContent(List<ChapterDraft> chapters) {
        for (ChapterDraft chapter : chapters) {
            String content = TextChunker.stripPageMarkers(chapter.content()).replace("[[HEADING]]", "").strip();
            if (!content.isBlank()) {
                return content;
            }
        }
        return "";
    }

    private JsonNode parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.strip();
        if (cleaned.startsWith("```")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline >= 0) {
                cleaned = cleaned.substring(firstNewline + 1);
            }
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.substring(0, cleaned.length() - 3);
            }
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return objectMapper.readTree(cleaned.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private String clean(String value, int max) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replaceAll("\\s+", " ").strip()
                .replaceAll("^[\"'“”]+|[\"'“”]+$", "");
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned;
    }

    /**
     * Models often prefix a chapter summary with "摘要：" or "总结：" even though
     * the prompt asks for the summary text only. Strip the label so the UI and
     * prompts do not accumulate redundant prefixes.
     */
    private String stripSummaryPrefix(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.strip();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String prefix : SUMMARY_PREFIXES) {
                if (cleaned.startsWith(prefix)) {
                    cleaned = cleaned.substring(prefix.length()).strip();
                    changed = true;
                }
            }
        }
        return cleaned;
    }

    public record DocumentMeta(String title, String category, String summary) {
    }
}
