package com.chatbetter.knowledge;

public enum JobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    PARTIAL,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == PARTIAL || this == FAILED;
    }
}
