package com.agentcontrol.app.jira.web;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.ADMINISTER;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.jira.application.JiraIntake;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class JiraMappingApi {
    private final JiraIntake jira;
    private final OrganizationAccess access;

    JiraMappingApi(JiraIntake jira, OrganizationAccess access) {
        this.jira = jira;
        this.access = access;
    }

    @GetMapping("/{organizationId}/jira-mappings")
    List<Map<String, Object>> jiraMappings(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return jira.mappings(organizationId);
    }

    @PutMapping("/{organizationId}/jira-mappings/{projectKey}")
    Map<String, Object> mapJiraProject(Principal actor, @PathVariable UUID organizationId,
                                     @PathVariable String projectKey, @Valid @RequestBody JiraMappingInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        return jira.mapProject(organizationId, validatedProjectKey(projectKey), input.repositoryId());
    }

    @DeleteMapping("/{organizationId}/jira-mappings/{projectKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeJiraMapping(Principal actor, @PathVariable UUID organizationId, @PathVariable String projectKey) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        jira.removeMapping(organizationId, validatedProjectKey(projectKey));
    }

    private static String validatedProjectKey(String value) {
        if (!value.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Jira project key");
        }
        return value;
    }

    record JiraMappingInput(@NotNull UUID repositoryId) {}
}
