package com.chatbetter.knowledge;

import java.time.Instant;
import java.util.UUID;

public record JobResponse(
        UUID id,
        JobStatus status,
        int total,
        int processed,
        int failed,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt
) {

    public static JobResponse from(IngestionJob job) {
        return new JobResponse(
                job.getId(),
                job.getStatus(),
                job.getTotal(),
                job.getProcessed(),
                job.getFailed(),
                job.getErrorMessage(),
                job.getCreatedAt(),
                job.getStartedAt(),
                job.getCompletedAt()
        );
    }
}
