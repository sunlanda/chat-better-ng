package com.chatbetter.knowledge.ingest;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    void splitsLongTextAndKeepsEveryChunkUnderLimit() {
        String paragraph = "这是一个用于测试的中文段落，包含足够多的文字来触发分块逻辑。".repeat(6);
        String text = (paragraph + "\n\n").repeat(30);
        List<ChunkDraft> chunks = chunker.chunk(text, 500, 80, 100);
        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allMatch(chunk -> chunk.content().length() <= 600);
        assertThat(chunks.get(0).ordinal()).isEqualTo(1);
        assertThat(chunks.get(chunks.size() - 1).ordinal()).isEqualTo(chunks.size());
    }

    @Test
    void tracksPdfPageNumbers() {
        String paragraph = "这里是用于测试分页的中文内容，包含足够长度使每一页独立成块。".repeat(5);
        String text = "[[PAGE:1]]\n" + paragraph
                + "\n[[PAGE:2]]\n" + paragraph
                + "\n[[PAGE:3]]\n" + paragraph;
        List<ChunkDraft> chunks = chunker.chunk(text, 300, 0, 10);
        assertThat(chunks).hasSizeGreaterThanOrEqualTo(3);
        assertThat(chunks.get(0).pageNumber()).isEqualTo(1);
        assertThat(chunks.get(chunks.size() - 1).pageNumber()).isEqualTo(3);
    }

    @Test
    void removesPageMarkersForSummaries() {
        String result = TextChunker.stripPageMarkers("[[PAGE:1]]\nhello\n[[PAGE:2]]\nworld");
        assertThat(result).doesNotContain("[[PAGE:");
        assertThat(result).contains("hello").contains("world");
    }

    @Test
    void returnsEmptyForBlankInput() {
        assertThat(chunker.chunk("   \n\n ", 500, 50, 10)).isEmpty();
    }
}
