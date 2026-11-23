package com.agentcontrol.app.agent.web;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.ADMINISTER;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.organization.application.OrganizationAudit;
import com.agentcontrol.app.agent.application.RepositoryAgentGrants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class RepositoryAgentGrantApi {
    private final OrganizationAccess access;
    private final OrganizationAudit audit;
    private final RepositoryAgentGrants agentGrants;

    RepositoryAgentGrantApi(OrganizationAccess access, OrganizationAudit audit, RepositoryAgentGrants agentGrants) {
        this.access = access;
        this.audit = audit;
        this.agentGrants = agentGrants;
    }

    @GetMapping("/{organizationId}/repository-agent-grants")
    List<Map<String, Object>> repositoryGrants(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return agentGrants.grants(organizationId);
    }

    @PutMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grantRepositoryAccess(Principal actor, @PathVariable UUID organizationId,
                               @PathVariable UUID repositoryId, @PathVariable UUID agentId) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        agentGrants.grant(organizationId, repositoryId, agentId);
    }

    @PatchMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void updateRepositoryGrant(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID repositoryId,
            @PathVariable UUID agentId, @Valid @RequestBody GrantPermissions input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        agentGrants.updateGrant(organizationId, repositoryId, agentId, input.readSource(), input.runFixture());
        audit.record(organizationId, actor.getName(), "AGENT_PERMISSIONS_CHANGED", repositoryId + "/" + agentId,
                "readSource=" + input.readSource() + ", runFixture=" + input.runFixture());
    }

    record GrantPermissions(@NotNull Boolean readSource, @NotNull Boolean runFixture) {}

    @DeleteMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeRepositoryAccess(Principal actor, @PathVariable UUID organizationId,
                                @PathVariable UUID repositoryId, @PathVariable UUID agentId) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        agentGrants.revoke(organizationId, repositoryId, agentId);
    }
}
