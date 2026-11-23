package com.agentcontrol.app.organization.application;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.ADMINISTER;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import com.agentcontrol.app.OrganizationAccess;
import com.agentcontrol.app.organization.persistence.JpaOrganizationConfigurations;
import com.agentcontrol.core.PolicyDecision;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrganizationConfigurations {
    private final JpaOrganizationConfigurations configurations;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;

    OrganizationConfigurations(JpaOrganizationConfigurations configurations, OrganizationAccess access, OrganizationAudit audit) {
        this.configurations = configurations;
        this.access = access;
        this.audit = audit;
    }

    public record Change(String name, String value, Integer maxActiveTasks, Boolean active, String role) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> policyRevisions(String actor, UUID organizationId, UUID policyId) {
        access.require(actor, organizationId, READ);
        var revisions = configurations.policyRevisions(organizationId, policyId);
        if (revisions.isEmpty()) throw notFound();
        return revisions;
    }

    public List<Map<String, Object>> configurations(String actor, UUID organizationId,
                                             String kind) {
        access.require(actor, organizationId, READ);
        return configurations.list(organizationId, kind);
    }

    public Map<String, Object> configuration(String actor, UUID organizationId,
                                      String kind, UUID id) {
        access.require(actor, organizationId, READ);
        return configurations.find(organizationId, kind, id).orElseThrow(OrganizationConfigurations::notFound);
    }

    @Transactional
    public Map<String, Object> createConfiguration(String actor, UUID organizationId,
                                            String kind, Change input) {
        access.require(actor, organizationId, ADMINISTER);
        UUID id = UUID.randomUUID();
        String value = validatedValue(kind, input.value());
        validateAgentSettings(kind, input);
        var configuration = configurations.create(organizationId, kind, id, input.name().strip(), value, input.maxActiveTasks(), input.active(), input.role());
        audit.record(organizationId, actor, "CONFIGURATION_CREATED", id.toString(), kind);
        return configuration;
    }

    @Transactional
    public Map<String, Object> updateConfiguration(String actor, UUID organizationId,
                                            String kind, UUID id,
                                            Change input) {
        access.require(actor, organizationId, ADMINISTER);
        String value = validatedValue(kind, input.value());
        validateAgentSettings(kind, input);
        var configuration = configurations.update(organizationId, kind, id, input.name().strip(), value, input.maxActiveTasks(), input.active(), input.role())
                .orElseThrow(OrganizationConfigurations::notFound);
        audit.record(organizationId, actor, "CONFIGURATION_UPDATED", id.toString(), kind);
        return configuration;
    }

    @Transactional
    public void deleteConfiguration(String actor, UUID organizationId,
                             String kind, UUID id) {
        access.require(actor, organizationId, ADMINISTER);
        try {
            if (!configurations.delete(organizationId, kind, id)) {
                throw notFound();
            }
        } catch (DataIntegrityViolationException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Remove the Jira project mapping before deleting the repository");
        }
        audit.record(organizationId, actor, "CONFIGURATION_DELETED", id.toString(), kind);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static String validatedValue(String kind, String rawValue) {
        String value = rawValue.strip();
        try {
            switch (kind) {
                case "agents" -> {
                    if (!value.equals("MOCK")) throw new IllegalArgumentException();
                }
                case "policies" -> PolicyDecision.valueOf(value);
                case "repositories" -> {
                    URI uri = URI.create(value);
                    if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                            || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                        throw new IllegalArgumentException();
                    }
                }
                default -> throw new IllegalArgumentException();
            }
            return value;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid configuration value for " + kind);
        }
    }

    private static void validateAgentSettings(String kind, Change input) {
        if (!"agents".equals(kind) && (input.maxActiveTasks() != null || input.active() != null || input.role() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agent settings apply only to agents");
        }
    }
}
