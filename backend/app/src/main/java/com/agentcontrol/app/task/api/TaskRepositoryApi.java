package com.agentcontrol.app.task.api;

import com.agentcontrol.app.task.application.TaskRepositories;
import com.agentcontrol.app.task.application.TaskRepositories.RepositoryCandidate;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class TaskRepositoryApi {
    private final TaskRepositories repositories;

    TaskRepositoryApi(TaskRepositories repositories) {
        this.repositories = repositories;
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/repository-candidates")
    List<RepositoryCandidate> repositoryCandidates(Principal actor, @PathVariable UUID organizationId,
                                                   @PathVariable UUID taskId) {
        return repositories.repositoryCandidates(actor.getName(), organizationId, taskId);
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/repository")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void selectTaskRepository(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                              @RequestParam UUID repositoryId) {
        repositories.selectTaskRepository(actor.getName(), organizationId, taskId, repositoryId);
    }
}
