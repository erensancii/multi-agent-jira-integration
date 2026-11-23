package com.agentcontrol.app.organization.persistence;

import com.agentcontrol.core.organization.OrganizationRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "organization_member")
@IdClass(OrganizationMemberEntity.Key.class)
class OrganizationMemberEntity {
    @Id
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Id
    @Column(nullable = false, length = 120)
    private String username;

    @Column(nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private OrganizationRole role;

    protected OrganizationMemberEntity() {}

    OrganizationMemberEntity(UUID organizationId, String username, OrganizationRole role) {
        this.organizationId = organizationId;
        this.username = username;
        this.role = role;
    }

    public record Key(UUID organizationId, String username) implements Serializable {}
}
