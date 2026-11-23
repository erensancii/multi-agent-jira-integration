package com.agentcontrol.app.organization.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "organization")
class OrganizationEntity {
    @Id
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    protected OrganizationEntity() {}

    OrganizationEntity(UUID id, String name) {
        this.id = id;
        this.name = name;
    }
}
