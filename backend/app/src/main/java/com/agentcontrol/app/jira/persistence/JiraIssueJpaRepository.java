package com.agentcontrol.app.jira.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JiraIssueJpaRepository extends JpaRepository<JiraIssueEntity, JiraIssueEntity.Key> {
    List<JiraIssueEntity> findTop50ByOrganizationIdOrderByReceivedAtDescIssueIdDesc(UUID organizationId);
}
