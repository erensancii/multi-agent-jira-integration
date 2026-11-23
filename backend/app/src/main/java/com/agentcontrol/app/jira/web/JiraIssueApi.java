package com.agentcontrol.app.jira.web;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.jira.persistence.JiraIssueEntity;
import com.agentcontrol.app.jira.persistence.JiraIssueJpaRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class JiraIssueApi {
    private final OrganizationAccess access;
    private final JiraIssueJpaRepository inbox;

    JiraIssueApi(OrganizationAccess access, JiraIssueJpaRepository inbox) {
        this.access = access;
        this.inbox = inbox;
    }

    @GetMapping("/{organizationId}/jira-issues")
    List<Map<String, Object>> jiraIssues(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return inbox.findTop50ByOrganizationIdOrderByReceivedAtDescIssueIdDesc(organizationId)
                .stream().map(JiraIssueEntity::response).toList();
    }
}
