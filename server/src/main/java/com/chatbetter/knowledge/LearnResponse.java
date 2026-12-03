package com.chatbetter.knowledge;

import java.util.UUID;

public record LearnResponse(UUID jobId, JobStatus status, int total) {
}
