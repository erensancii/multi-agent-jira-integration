package com.agentcontrol.app.organization.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "organization_configuration")
@IdClass(OrganizationConfigurationEntity.Key.class)
class OrganizationConfigurationEntity {
    @Id
    @Column(name = "organization_id")
    private UUID organizationId;
    @Id
    private String kind;
    @Id
    private UUID id;
    private String name;
    private String value;
    @Column(name = "max_active_tasks")
    private int maxActiveTasks;
    @Column(name = "agent_active")
    private boolean active = true;
    @Column(name = "agent_role")
    private String role = "DEVELOPER";

    protected OrganizationConfigurationEntity() {}

    OrganizationConfigurationEntity(Key key) {
        organizationId = key.organizationId();
        kind = key.kind();
        id = key.id();
    }

    void update(String name, String value, Integer maxActiveTasks, Boolean active, String role) {
        this.name = name;
        this.value = value;
        if (maxActiveTasks != null) this.maxActiveTasks = maxActiveTasks;
        if (active != null) this.active = active;
        if (role != null) this.role = role;
    }

    Map<String, Object> response() {
        return Map.of("id", id, "name", name, "value", value, "max_active_tasks", maxActiveTasks,
                "agent_active", active, "agent_role", role);
    }

    public record Key(UUID organizationId, String kind, UUID id) implements Serializable {}
}
