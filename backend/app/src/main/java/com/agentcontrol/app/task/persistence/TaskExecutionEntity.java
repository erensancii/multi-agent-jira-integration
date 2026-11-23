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
@Table(name = "task_execution")
@IdClass(TaskExecutionEntity.Key.class)
class TaskExecutionEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;
    @Id
    @Column(name = "task_id")
    private UUID taskId;
    @Id
    private UUID id;
    private String provider;
    private String status;
    @Column(name = "artifact_sha256")
    private String artifactSha256;
    @Column(name = "fixture_passed")
    private boolean fixturePassed;
    @Column(name = "duration_ms")
    private long durationMs;
    @Column(name = "recorded_at")
    private Instant recordedAt;
    @Column(name = "isolation_mode")
    private String isolationMode;
    @Column(name = "fixture_checks")
    private String fixtureChecks;
    @Column(name = "runtime_failed")
    private boolean runtimeFailed;

    protected TaskExecutionEntity() {}

    public record Key(UUID organizationId, UUID taskId, UUID id) implements Serializable {}
}
