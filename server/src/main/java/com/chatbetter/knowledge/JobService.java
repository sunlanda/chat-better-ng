package com.chatbetter.knowledge;

import com.chatbetter.common.ApiException;
import com.chatbetter.common.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class JobService {

    private final IngestionJobRepository jobRepository;

    public JobService(IngestionJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional(readOnly = true)
    public JobResponse get(UUID id) {
        return jobRepository.findById(id)
                .map(JobResponse::from)
                .orElseThrow(() -> ApiException.notFound("JOB_NOT_FOUND", "学习任务不存在"));
    }

    @Transactional(readOnly = true)
    public PageResponse<JobResponse> list(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.from(
                jobRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(safePage, safeSize)),
                JobResponse::from
        );
    }
}
