package com.agentcontrol.app.jira.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "jira_issue_inbox")
@IdClass(JiraIssueEntity.Key.class)
public class JiraIssueEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;

    @Id
    @Column(name = "issue_id")
    private String issueId;

    @Column(name = "issue_key")
    private String issueKey;

    @Column(name = "project_key")
    private String projectKey;

    @Column(name = "jira_event")
    private String jiraEvent;

    @Column(name = "received_at")
    private Instant receivedAt;

    protected JiraIssueEntity() {}

    public Map<String, Object> response() {
        return Map.of("issue_id", issueId, "issue_key", issueKey, "project_key", projectKey,
                "jira_event", jiraEvent, "received_at", Timestamp.from(receivedAt));
    }

    public record Key(UUID organizationId, String issueId) implements Serializable {}
}
