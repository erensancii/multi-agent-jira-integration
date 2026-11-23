package com.agentcontrol.app.organization.persistence;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface OrganizationConfigurationJpaRepository
        extends JpaRepository<OrganizationConfigurationEntity, OrganizationConfigurationEntity.Key> {
    List<OrganizationConfigurationEntity> findByOrganizationIdAndKindOrderByNameAscIdAsc(UUID organizationId, String kind);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<OrganizationConfigurationEntity> findByOrganizationIdAndKindAndId(UUID organizationId, String kind, UUID id);

    Optional<AgentSummary> findFirstByOrganizationIdAndKindAndValueAndActiveTrueAndRoleOrderByNameAscIdAsc(
            UUID organizationId, String kind, String value, String role);

    interface AgentSummary {
        UUID getId();
        String getName();
    }
}
