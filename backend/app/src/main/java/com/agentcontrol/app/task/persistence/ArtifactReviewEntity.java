package com.agentcontrol.app.task.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "artifact_review")
@IdClass(ArtifactReviewEntity.Key.class)
class ArtifactReviewEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;
    @Id
    @Column(name = "task_id")
    private UUID taskId;
    @Id
    private UUID id;
    @Column(name = "artifact_sha256")
    private String artifactSha256;
    @Column(name = "requested_by")
    private String requestedBy;
    @Column(name = "requested_at")
    private Instant requestedAt;
    @Column(name = "expires_at")
    private Instant expiresAt;
    @Column(name = "decided_by")
    private String decidedBy;
    @Column(name = "decided_at")
    private Instant decidedAt;
    private String status;

    protected ArtifactReviewEntity() {}

    public record Key(UUID organizationId, UUID taskId, UUID id) implements Serializable {}
}
