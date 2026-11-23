package com.agentcontrol.app.jira.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import com.agentcontrol.app.jira.persistence.JiraIntakeStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JiraIntake {
    private final JiraIntakeStore store;

    JiraIntake(JiraIntakeStore store) {
        this.store = store;
    }

    @Transactional
    public void receive(UUID organizationId, String issueId, String issueKey, String projectKey, String event,
                        UUID cloudId, int priorityRank, String summary) {
        receive(organizationId, issueId, issueKey, projectKey, event, cloudId, priorityRank, summary, null);
    }

    @Transactional
    public void receive(UUID organizationId, String issueId, String issueKey, String projectKey, String event,
                        UUID cloudId, int priorityRank, String summary, String description) {
        lockOrganization(organizationId);
        store.insertIssue(organizationId, issueId, issueKey, projectKey, event, cloudId, priorityRank, summary, description);
        store.enqueue(organizationId, projectKey);
    }

    public List<Map<String, Object>> mappings(UUID organizationId) {
        return store.mappings(organizationId);
    }

    @Transactional
    public Map<String, Object> mapProject(UUID organizationId, String projectKey, UUID repositoryId) {
        lockOrganization(organizationId);
        boolean mapped = store.mapProject(organizationId, projectKey, repositoryId);
        if (!mapped) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found");
        }
        int queued = store.enqueue(organizationId, projectKey);
        return Map.of("projectKey", projectKey, "repositoryId", repositoryId, "queuedTasks", queued);
    }

    @Transactional
    public void removeMapping(UUID organizationId, String projectKey) {
        lockOrganization(organizationId);
        if (!store.removeMapping(organizationId, projectKey)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project mapping not found");
        }
    }

    // Serialize intake and mapping changes within the tenant so neither can miss the other's insert.
    private void lockOrganization(UUID organizationId) {
        if (!store.lockOrganization(organizationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
        }
    }
}
