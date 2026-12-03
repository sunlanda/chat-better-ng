package com.chatbetter.knowledge.ingest;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ChapterSplitter {

    private static final int MAX_CHAPTERS = 60;
    private static final Pattern MD_HEADING = Pattern.compile("^#{1,6}\\s+(.+)$");
    private static final Pattern CHAPTER_CN = Pattern.compile("^第[一二三四五六七八九十百千0-9]{1,5}[章节篇部][\\s、.．:：]*(.{0,80})$");
    private static final Pattern SECTION_CN = Pattern.compile("^[一二三四五六七八九十]{1,3}[、.．]\\s*(.{1,70})$");
    private static final Pattern APPENDIX = Pattern.compile("^(附录|附件)[A-Za-z0-9一二三四五六七八九十]{0,3}[\\s、.．:：]*(.{0,70})$");
    private static final Pattern NUMBERED = Pattern.compile("^\\d{1,2}(?:\\.\\d{1,2}){0,2}[、.．]\\s+.{1,60}$");
    private static final Pattern CHAPTER_EN = Pattern.compile("^(chapter|section|part)\\s+[0-9ivxlc]+.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_MARKER = Pattern.compile("\\[\\[PAGE:(\\d+)]]");

    public List<ChapterDraft> split(String raw, String fallbackTitle) {
        String normalized = normalize(raw);
        if (normalized.isBlank()) {
            return List.of();
        }
        String[] lines = normalized.split("\\n", -1);
        List<MutableChapter> chapters = new ArrayList<>();
        MutableChapter current = new MutableChapter("文档概述");
        boolean hasExplicitHeading = false;

        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.isBlank() || PAGE_MARKER.matcher(trimmed).matches()) {
                if (!trimmed.isBlank()) {
                    current.content.append(trimmed).append('\n');
                } else {
                    current.content.append('\n');
                }
                continue;
            }
            String heading = headingTitle(trimmed);
            if (heading != null) {
                if (hasExplicitHeading || !current.content.toString().isBlank()) {
                    addIfNotBlank(chapters, current);
                }
                current = new MutableChapter(cleanTitle(heading, fallbackTitle));
                hasExplicitHeading = true;
                current.content.append("[[HEADING]]").append(trimmed).append('\n');
            } else {
                current.content.append(trimmed).append('\n');
            }
        }
        addIfNotBlank(chapters, current);

        if (!hasExplicitHeading || chapters.isEmpty()) {
            String text = normalized.strip();
            if (text.isBlank()) {
                return List.of();
            }
            return List.of(new ChapterDraft(1, cleanTitle(fallbackTitle, "全文"), text));
        }

        List<ChapterDraft> result = new ArrayList<>();
        for (MutableChapter chapter : chapters) {
            String content = chapter.content.toString().replace("[[HEADING]]", "").strip();
            if (TextChunker.stripPageMarkers(content).isBlank()) {
                continue;
            }
            result.add(new ChapterDraft(result.size() + 1, cleanTitle(chapter.title, fallbackTitle), content));
        }
        if (result.isEmpty()) {
            return List.of(new ChapterDraft(1, cleanTitle(fallbackTitle, "全文"), normalized.strip()));
        }
        if (result.size() > MAX_CHAPTERS) {
            List<ChapterDraft> capped = new ArrayList<>(result.subList(0, MAX_CHAPTERS - 1));
            StringBuilder rest = new StringBuilder();
            for (ChapterDraft chapter : result.subList(MAX_CHAPTERS - 1, result.size())) {
                rest.append(chapter.content()).append("\n\n");
            }
            capped.add(new ChapterDraft(MAX_CHAPTERS, "其他章节", rest.toString().strip()));
            return capped;
        }
        return result;
    }

    private void addIfNotBlank(List<MutableChapter> chapters, MutableChapter chapter) {
        String content = chapter.content.toString().replace("[[HEADING]]", "");
        if (!TextChunker.stripPageMarkers(content).isBlank()) {
            chapters.add(chapter);
        }
    }

    private String headingTitle(String line) {
        if (line.length() > 140) {
            return null;
        }
        Matcher markdown = MD_HEADING.matcher(line);
        if (markdown.matches()) {
            return markdown.group(1).strip();
        }
        if (CHAPTER_CN.matcher(line).matches() || APPENDIX.matcher(line).matches()
                || CHAPTER_EN.matcher(line).matches()) {
            return line;
        }
        if (line.length() <= 70 && SECTION_CN.matcher(line).matches()) {
            return line;
        }
        if (line.length() <= 64 && NUMBERED.matcher(line).matches() && !line.endsWith("。")) {
            return line;
        }
        return null;
    }

    private String cleanTitle(String title, String fallback) {
        String value = title == null ? "" : title.strip();
        value = value.replaceAll("^#+\\s*", "").replaceAll("\\s+", " ");
        if (value.isBlank()) {
            value = fallback == null || fallback.isBlank() ? "未命名章节" : fallback;
        }
        return value.length() > 200 ? value.substring(0, 200) : value;
    }

    private String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\f', '\n')
                .replace("\u0000", "")
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n");
    }

    private static final class MutableChapter {
        private final String title;
        private final StringBuilder content = new StringBuilder();

        private MutableChapter(String title) {
            this.title = title;
        }
    }
}
