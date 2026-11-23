package com.agentcontrol.app.organization.persistence;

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
@Table(name = "policy_revision")
@IdClass(PolicyRevisionEntity.Key.class)
class PolicyRevisionEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;
    @Id
    @Column(name = "policy_id")
    private UUID policyId;
    @Id
    private int version;
    private String action;
    private String decision;
    @Column(name = "created_at")
    private Instant createdAt;

    protected PolicyRevisionEntity() {}

    Map<String, Object> response() {
        return Map.of("version", version, "action", action, "decision", decision,
                "created_at", Timestamp.from(createdAt));
    }

    public record Key(UUID organizationId, UUID policyId, int version) implements Serializable {}
}
