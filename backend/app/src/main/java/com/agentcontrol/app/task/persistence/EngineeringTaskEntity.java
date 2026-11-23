package com.agentcontrol.app.task.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "engineering_task")
@IdClass(EngineeringTaskEntity.Key.class)
public class EngineeringTaskEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;

    @Id
    private UUID id;

    protected EngineeringTaskEntity() {}

    public record Key(UUID organizationId, UUID id) implements Serializable {}
}
