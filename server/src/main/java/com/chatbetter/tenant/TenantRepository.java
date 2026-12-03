package com.chatbetter.tenant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

    Optional<Tenant> findBySlug(String slug);

    Optional<Tenant> findByPublicKey(String publicKey);

    boolean existsBySlug(String slug);

    boolean existsByPublicKey(String publicKey);
}
