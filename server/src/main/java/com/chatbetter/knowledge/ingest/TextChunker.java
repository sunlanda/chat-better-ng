package com.chatbetter.knowledge.ingest;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class TextChunker {

    private static final Pattern PAGE_MARKER = Pattern.compile("\\[\\[PAGE:(\\d+)]]");

    public List<ChunkDraft> chunk(String raw, int chunkSize, int overlap, int maxChunks) {
        int size = Math.max(300, chunkSize);
        int overlapChars = Math.max(0, Math.min(overlap, size / 2));
        Cleaned cleaned = clean(raw);
        String text = cleaned.text();
        if (text.isBlank()) {
            return List.of();
        }

        List<ChunkDraft> chunks = new ArrayList<>();
        int start = 0;
        int ordinal = 1;
        while (start < text.length() && chunks.size() < maxChunks) {
            int maxEnd = Math.min(start + size, text.length());
            int end = maxEnd;
            if (maxEnd < text.length()) {
                int minimum = start + Math.max(size / 2, 150);
                int paragraph = text.lastIndexOf("\n\n", maxEnd);
                int line = text.lastIndexOf('\n', maxEnd);
                int sentence = lastSentenceBoundary(text, maxEnd, minimum);
                if (paragraph > minimum) {
                    end = paragraph + 2;
                } else if (line > minimum) {
                    end = line + 1;
                } else if (sentence > minimum) {
                    end = sentence + 1;
                }
            }
            if (end <= start) {
                end = maxEnd;
            }
            String piece = text.substring(start, end).strip();
            if (!piece.isBlank()) {
                chunks.add(new ChunkDraft(ordinal++, piece, pageAt(cleaned.boundaries(), start)));
            }
            if (end >= text.length()) {
                break;
            }
            int next = Math.max(end - overlapChars, start + 1);
            while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
                next++;
            }
            start = next;
        }
        return chunks;
    }

    public static String stripPageMarkers(String text) {
        if (text == null) {
            return "";
        }
        return PAGE_MARKER.matcher(text).replaceAll("\n").replaceAll("\\n{3,}", "\n\n").strip();
    }

    private int lastSentenceBoundary(String text, int maxEnd, int minimum) {
        for (int i = maxEnd; i > minimum; i--) {
            char ch = text.charAt(i - 1);
            if (ch == '。' || ch == '！' || ch == '？' || ch == ';' || ch == '；'
                    || ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                return i - 1;
            }
        }
        return -1;
    }

    private Integer pageAt(List<PageBoundary> boundaries, int position) {
        Integer page = null;
        for (PageBoundary boundary : boundaries) {
            if (boundary.position() <= position) {
                page = boundary.page();
            } else {
                break;
            }
        }
        return page;
    }

    private Cleaned clean(String raw) {
        if (raw == null) {
            return new Cleaned("", List.of());
        }
        String normalized = raw.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\f', '\n')
                .replace("\u0000", "")
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .stripLeading();
        Matcher matcher = PAGE_MARKER.matcher(normalized);
        StringBuilder text = new StringBuilder();
        List<PageBoundary> boundaries = new ArrayList<>();
        int cursor = 0;
        while (matcher.find()) {
            text.append(normalized, cursor, matcher.start());
            boundaries.add(new PageBoundary(text.length(), Integer.parseInt(matcher.group(1))));
            if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') {
                text.append('\n');
            }
            cursor = matcher.end();
        }
        text.append(normalized.substring(cursor));
        return new Cleaned(text.toString().strip(), List.copyOf(boundaries));
    }

    private record Cleaned(String text, List<PageBoundary> boundaries) {
    }

    private record PageBoundary(int position, int page) {
    }
}
