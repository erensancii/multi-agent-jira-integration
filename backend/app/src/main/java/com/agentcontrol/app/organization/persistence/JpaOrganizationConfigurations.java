package com.agentcontrol.app.organization.persistence;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class JpaOrganizationConfigurations {
    public record AgentSnapshot(UUID id, String name) {}

    public Optional<AgentSnapshot> activeMockDeveloper(UUID organizationId) {
        return configurations.findFirstByOrganizationIdAndKindAndValueAndActiveTrueAndRoleOrderByNameAscIdAsc(
                organizationId, "agents", "MOCK", "DEVELOPER")
                .map(agent -> new AgentSnapshot(agent.getId(), agent.getName()));
    }
    private final OrganizationConfigurationJpaRepository configurations;
    private final PolicyRevisionJpaRepository revisions;
    private final EntityManager entities;

    JpaOrganizationConfigurations(OrganizationConfigurationJpaRepository configurations,
                                  PolicyRevisionJpaRepository revisions, EntityManager entities) {
        this.configurations = configurations;
        this.revisions = revisions;
        this.entities = entities;
    }

    public List<Map<String, Object>> policyRevisions(UUID organizationId, UUID policyId) {
        return revisions.findByOrganizationIdAndPolicyIdOrderByVersionAsc(organizationId, policyId)
                .stream().map(PolicyRevisionEntity::response).toList();
    }

    public List<Map<String, Object>> list(UUID organizationId, String kind) {
        return configurations.findByOrganizationIdAndKindOrderByNameAscIdAsc(organizationId, kind)
                .stream().map(OrganizationConfigurationEntity::response).toList();
    }

    public Optional<Map<String, Object>> find(UUID organizationId, String kind, UUID id) {
        return configurations.findById(new OrganizationConfigurationEntity.Key(organizationId, kind, id))
                .map(OrganizationConfigurationEntity::response);
    }

    public Map<String, Object> create(UUID organizationId, String kind, UUID id, String name, String value,
                                      Integer maxActiveTasks, Boolean active, String role) {
        var configuration = new OrganizationConfigurationEntity(new OrganizationConfigurationEntity.Key(organizationId, kind, id));
        configuration.update(name, value, maxActiveTasks, active, role);
        entities.persist(configuration);
        configurations.flush();
        return configuration.response();
    }

    public Optional<Map<String, Object>> update(UUID organizationId, String kind, UUID id, String name, String value,
                                                Integer maxActiveTasks, Boolean active, String role) {
        return configurations.findByOrganizationIdAndKindAndId(organizationId, kind, id).map(configuration -> {
            configuration.update(name, value, maxActiveTasks, active, role);
            configurations.flush();
            return configuration.response();
        });
    }

    public boolean delete(UUID organizationId, String kind, UUID id) {
        var configuration = configurations.findByOrganizationIdAndKindAndId(organizationId, kind, id);
        if (configuration.isEmpty()) return false;
        configurations.delete(configuration.get());
        configurations.flush();
        return true;
    }
}
