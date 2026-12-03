package com.chatbetter.config;

import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.IngestionJob;
import com.chatbetter.knowledge.IngestionJobRepository;
import com.chatbetter.knowledge.JobStatus;
import com.chatbetter.knowledge.KnowledgeDocument;
import com.chatbetter.knowledge.KnowledgeDocumentRepository;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Recovers rows that were in-flight when a single-node process stopped.
 * This is intentionally a single-instance recovery; see docs/deployment.md
 * before running multiple server replicas against the same database.
 */
@Component
@Order(2)
public class StaleStateRecovery implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StaleStateRecovery.class);

    private final TenantRepository tenantRepository;
    private final KnowledgeDocumentRepository documentRepository;
    private final IngestionJobRepository jobRepository;

    public StaleStateRecovery(TenantRepository tenantRepository,
                              KnowledgeDocumentRepository documentRepository,
                              IngestionJobRepository jobRepository) {
        this.tenantRepository = tenantRepository;
        this.documentRepository = documentRepository;
        this.jobRepository = jobRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Tenant> tenants = tenantRepository.findAll();
        int docs = 0;
        int jobs = 0;
        for (Tenant tenant : tenants) {
            TenantContext.set(tenant.getId());
            try {
                for (KnowledgeDocument document : documentRepository.findByStatus(DocumentStatus.PROCESSING)) {
                    document.setStatus(DocumentStatus.FAILED);
                    document.setErrorMessage("服务重启导致学习中断，请重新学习该文档");
                    documentRepository.save(document);
                    docs++;
                }
                for (IngestionJob job : jobRepository.findByStatusIn(List.of(JobStatus.QUEUED, JobStatus.RUNNING))) {
                    job.setStatus(JobStatus.FAILED);
                    job.setErrorMessage("服务重启导致学习任务中断，请重新发起学习");
                    job.setCompletedAt(Instant.now());
                    jobRepository.save(job);
                    jobs++;
                }
            } finally {
                TenantContext.clear();
            }
        }
        if (docs > 0 || jobs > 0) {
            log.warn("Recovered stale state: {} documents, {} jobs", docs, jobs);
        }
    }
}
