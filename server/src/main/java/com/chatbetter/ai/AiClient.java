package com.chatbetter.ai;

import java.util.List;
import java.util.function.Consumer;

public interface AiClient {

    boolean isEnabled();

    List<float[]> embed(List<String> inputs);

    String complete(List<ChatTurn> messages, int maxTokens);

    void stream(List<ChatTurn> messages, Consumer<String> onDelta);
}
