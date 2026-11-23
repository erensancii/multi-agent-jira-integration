package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAudit;

import com.agentcontrol.app.task.persistence.TaskLifecycleStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JiraTaskAssignment {
    static final int MAX_ATTEMPTS = com.agentcontrol.core.task.TaskRetryPolicy.MAX_ATTEMPTS;

    private final OrganizationAudit audit;
    private final MockPolicies policies;
    private final TaskLifecycleStore taskStore;

    JiraTaskAssignment(OrganizationAudit audit, MockPolicies policies, TaskLifecycleStore taskStore) {
        this.audit = audit;
        this.policies = policies;
        this.taskStore = taskStore;
    }

    @Transactional
    public void assignNext() {
        var available = taskStore.lockNext(MockPolicies.JIRA_EXECUTION_NOT_PAUSED);
        available.ifPresent(task -> assign(task.organizationId(), task.taskId(), MockWorker.AUDIT_ACTOR, null, false));
    }

    @Transactional
    public Map<String, Object> assign(UUID organizationId, UUID taskId, String actor, UUID requestedAgentId) {
        return assign(organizationId, taskId, actor, requestedAgentId, true);
    }

    private Map<String, Object> assign(UUID organizationId, UUID taskId, String actor, UUID requestedAgentId, boolean requireCandidate) {
        var task = lockTask(organizationId, taskId);
        if ("CANCELLED".equals(task.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled tasks cannot be assigned");
        }
        if (!"QUEUED".equals(task.get("status"))) {
            if (requestedAgentId != null && !requestedAgentId.equals(task.get("agent_id"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Task is no longer available for this assignment");
            }
            return assignment(task.get("status"), task.get("agent_id"), task.get("agent_name"));
        }

        // Serialize load-based selections for this organization across workers and manual requests.
        taskStore.lockOrganization(organizationId);
        if (policies.jiraExecutionPaused(organizationId)) {
            if (requireCandidate) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Jira execution is paused for this organization");
            }
            return Map.of("status", "QUEUED");
        }
        var agent = taskStore.selectAgent(organizationId, (UUID) task.get("repository_id"), requestedAgentId)
                .orElse(null);
        if (agent == null) {
            if (requireCandidate) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "No mock agent has the required permissions and available task capacity");
            }
            return Map.of("status", "QUEUED");
        }
        taskStore.assign(organizationId, taskId, agent);
        audit.record(organizationId, actor, "TASK_ASSIGNED", taskId.toString(), agent.id().toString());
        return assignment("ASSIGNED", agent.id(), agent.name());
    }

    @Transactional
    public void cancel(UUID organizationId, UUID taskId, String actor) {
        String status = (String) lockTask(organizationId, taskId).get("status");
        if ("CANCELLED".equals(status)) return;
        if (!"QUEUED".equals(status) && !"ASSIGNED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only queued or assigned tasks can be cancelled");
        }
        taskStore.cancel(organizationId, taskId, "QUEUED".equals(status) ? 2 : 3);
        audit.record(organizationId, actor, "TASK_CANCELLED", taskId.toString(), "CANCELLED");
    }

    @Transactional
    public Map<String, Object> retry(UUID organizationId, UUID taskId, String actor) {
        var task = lockTask(organizationId, taskId);
        String status = (String) task.get("status");
        if (!"FAILED".equals(status) && !"BLOCKED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only failed or blocked Jira tasks can be retried");
        }
        var existing = taskStore.findRetry(organizationId, taskId);
        if (existing.isPresent()) return existing.get();
        int attempt = (int) task.get("attempt_number");
        if (attempt >= MAX_ATTEMPTS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Jira task attempt limit reached");
        }

        UUID next = UUID.randomUUID();
        taskStore.enqueueRetry(organizationId, taskId, next);
        audit.record(organizationId, actor, "TASK_RETRY_REQUESTED", next.toString(), taskId.toString());
        return Map.of("id", next, "status", "QUEUED", "retry_of", taskId, "attempt_number", attempt + 1);
    }

    private Map<String, Object> lockTask(UUID organizationId, UUID taskId) {
        return taskStore.lockJiraTask(organizationId, taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found"));
    }

    public List<Map<String, Object>> events(UUID organizationId, UUID taskId) {
        if (!taskStore.exists(organizationId, taskId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        return taskStore.events(organizationId, taskId);
    }

    private static Map<String, Object> assignment(Object status, Object agentId, Object agentName) {
        return Map.of("status", status, "agentId", agentId, "agentName", agentName);
    }

}
