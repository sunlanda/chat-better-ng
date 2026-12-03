package com.chatbetter.knowledge;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface IngestionJobRepository extends JpaRepository<IngestionJob, UUID> {

    Page<IngestionJob> findAllByOrderByCreatedAtDesc(Pageable pageable);

    List<IngestionJob> findByStatusIn(Collection<JobStatus> statuses);
}
