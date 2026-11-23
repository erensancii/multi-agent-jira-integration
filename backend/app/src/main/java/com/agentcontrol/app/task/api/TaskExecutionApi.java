package com.agentcontrol.app.task.api;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.task.persistence.EngineeringTaskEntity;
import com.agentcontrol.app.task.persistence.TaskExecutionReads;
import com.agentcontrol.app.task.persistence.EngineeringTaskJpaRepository;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class TaskExecutionApi {
    private final OrganizationAccess access;
    private final EngineeringTaskJpaRepository tasks;
    private final TaskExecutionReads executions;

    TaskExecutionApi(OrganizationAccess access, EngineeringTaskJpaRepository tasks, TaskExecutionReads executions) {
        this.access = access;
        this.tasks = tasks;
        this.executions = executions;
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/executions")
    List<Map<String, Object>> list(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        if (!tasks.existsById(new EngineeringTaskEntity.Key(organizationId, taskId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return executions.list(organizationId, taskId);
    }
}
