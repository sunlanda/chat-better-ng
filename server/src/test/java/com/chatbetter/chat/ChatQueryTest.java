package com.chatbetter.chat;

import com.chatbetter.ai.ChatTurn;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatQueryTest {

    @Test
    void usesOnlyCurrentQuestionWithoutHistory() {
        assertThat(ChatService.buildRetrievalQuery("如何安装？", List.of()))
                .isEqualTo("如何安装？");
    }

    @Test
    void prefixesTheMostRecentUserMessageForFollowUps() {
        List<ChatTurn> history = List.of(
                ChatTurn.user("你们的设备支持哪些网络？"),
                ChatTurn.assistant("支持有线与 Wi-Fi。"),
                ChatTurn.user("安装步骤是什么？"),
                ChatTurn.assistant("先连接电源。")
        );
        String query = ChatService.buildRetrievalQuery("那售后呢？", history);
        assertThat(query).isEqualTo("安装步骤是什么？\n那售后呢？");
    }

    @Test
    void truncatesPreviousTurnToFiveHundredCharacters() {
        String longPrevious = "长".repeat(900);
        String query = ChatService.buildRetrievalQuery("然后呢？", List.of(ChatTurn.user(longPrevious)));
        assertThat(query.length()).isLessThanOrEqualTo(2_000);
        assertThat(query).endsWith("\n然后呢？");
        assertThat(query).startsWith("长".repeat(500));
    }

    @Test
    void capsCombinedQueryAtTwoThousandCharacters() {
        String prior = "问".repeat(1_900);
        String current = "答".repeat(1_900);
        String query = ChatService.buildRetrievalQuery(current, List.of(ChatTurn.user(prior)));
        assertThat(query.length()).isLessThanOrEqualTo(2_000);
    }

    @Test
    void ignoresHistoryEntriesWithBlankContent() {
        List<ChatTurn> history = List.of(
                ChatTurn.assistant("  "),
                ChatTurn.user(null)
        );
        assertThat(ChatService.buildRetrievalQuery("独立问题", history)).isEqualTo("独立问题");
    }
}
