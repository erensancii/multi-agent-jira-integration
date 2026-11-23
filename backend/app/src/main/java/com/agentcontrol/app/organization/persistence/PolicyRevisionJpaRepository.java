package com.agentcontrol.app.organization.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PolicyRevisionJpaRepository extends JpaRepository<PolicyRevisionEntity, PolicyRevisionEntity.Key> {
    List<PolicyRevisionEntity> findByOrganizationIdAndPolicyIdOrderByVersionAsc(UUID organizationId, UUID policyId);
}
