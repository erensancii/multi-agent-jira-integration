package com.agentcontrol.app.task.application;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.DISPATCH;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.SOURCE_READ;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.organization.application.OrganizationAudit;
import com.agentcontrol.app.task.persistence.TaskRepositoryStore;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TaskRepositories {
    private final TaskRepositoryStore store;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;

    TaskRepositories(TaskRepositoryStore store, OrganizationAccess access, OrganizationAudit audit) {
        this.store = store;
        this.access = access;
        this.audit = audit;
    }

    public List<RepositoryCandidate> repositoryCandidates(String actor, UUID organizationId,
                                                    UUID taskId) {
        access.require(actor, organizationId, SOURCE_READ);
        var scope = repositoryScope(organizationId, taskId, false);
        return store.list(organizationId, scope).stream().map(repository -> {
                    UUID id = repository.id();
                    String name = repository.name();
                    if (id.equals(scope.repositoryId())) return new RepositoryCandidate(id, name, "TASK_REPOSITORY");
                    if (id.equals(scope.mappedRepositoryId())) return new RepositoryCandidate(id, name, "PROJECT_MAPPING");
                    return mentionsRepository(scope.context(), name) ? new RepositoryCandidate(id, name, "NAMED_IN_TASK") : null;
                }).filter(java.util.Objects::nonNull).limit(8).toList();
    }

    @Transactional
    public void selectTaskRepository(String actor, UUID organizationId, UUID taskId,
                               UUID repositoryId) {
        access.require(actor, organizationId, DISPATCH);
        access.require(actor, organizationId, SOURCE_READ);
        var scope = repositoryScope(organizationId, taskId, true);
        if (!"QUEUED".equals(scope.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only queued Jira tasks can change repository");
        }
        if (repositoryId.equals(scope.repositoryId())) return;
        String name = store.lockRepositoryName(organizationId, repositoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found"));
        if (!repositoryId.equals(scope.mappedRepositoryId()) && !mentionsRepository(scope.context(), name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Repository is not a candidate for this Jira task");
        }
        if (store.hasConflictingStandards(organizationId, taskId, repositoryId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unlink standards that apply to the current repository first");
        }
        store.select(organizationId, taskId, repositoryId, name);
        audit.record(organizationId, actor, "TASK_REPOSITORY_SELECTED", taskId.toString(), repositoryId.toString());
    }

    private TaskRepositoryStore.Scope repositoryScope(UUID organizationId, UUID taskId, boolean lock) {
        return store.scope(organizationId, taskId, lock)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found"));
    }

    private static boolean mentionsRepository(String context, String name) {
        if (name.length() < 3) return false;
        return java.util.regex.Pattern.compile("(?iu)(?<![\\p{L}\\p{N}_-])"
                + java.util.regex.Pattern.quote(name) + "(?![\\p{L}\\p{N}_-])").matcher(context).find();
    }

    public record RepositoryCandidate(UUID id, String name, String reason) {}
}
