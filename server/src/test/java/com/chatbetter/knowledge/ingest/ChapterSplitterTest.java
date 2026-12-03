package com.chatbetter.knowledge.ingest;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChapterSplitterTest {

    private final ChapterSplitter splitter = new ChapterSplitter();

    @Test
    void detectsMarkdownAndChineseChapterHeadings() {
        String text = """
                产品使用手册
                这是前言部分。

                # 第一章 安装
                打开包装并连接电源。

                ## 1.1 连接网络
                使用网线连接路由器。

                # 第二章 售后
                享受一年保修。
                """;
        List<ChapterDraft> chapters = splitter.split(text, "产品手册");
        assertThat(chapters).hasSizeGreaterThanOrEqualTo(3);
        assertThat(chapters.get(0).title()).isEqualTo("文档概述");
        assertThat(chapters.get(1).title()).contains("安装");
        assertThat(chapters.get(2).title()).contains("连接网络");
        assertThat(chapters.get(3).title()).contains("售后");
        assertThat(chapters.get(1).content()).contains("连接电源");
    }

    @Test
    void doesNotCreateAnEmptyChapterForAPageMarkerBeforeTheFirstHeading() {
        String text = "[[PAGE:1]]\n# 安装\n连接电源。\n";
        List<ChapterDraft> chapters = splitter.split(text, "手册");
        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).title()).contains("安装");
        assertThat(chapters.get(0).content()).doesNotContain("文档概述");
    }

    @Test
    void fallsBackToSingleChapterWithoutHeadings() {
        List<ChapterDraft> chapters = splitter.split("只有普通正文，没有章节标题。", "说明");
        assertThat(chapters).hasSize(1);
        assertThat(chapters.get(0).title()).isEqualTo("说明");
        assertThat(chapters.get(0).content()).contains("普通正文");
    }
}
