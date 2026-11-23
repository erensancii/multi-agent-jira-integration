package com.agentcontrol.app.task.api;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.task.application.TaskQueries;
import com.agentcontrol.core.organization.OrganizationRole.Permission;
import com.agentcontrol.core.task.TaskMode;
import com.agentcontrol.core.task.TaskStatus;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations/{organizationId}", headers = "X-AgentControl=1")
class TaskQueryApi {
    private final OrganizationAccess access;
    private final TaskQueries queries;

    TaskQueryApi(OrganizationAccess access, TaskQueries queries) {
        this.access = access;
        this.queries = queries;
    }

    @GetMapping("/jira-overview")
    Map<String, Object> overview(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, Permission.READ);
        return queries.overview(organizationId);
    }

    @GetMapping("/tasks")
    List<Map<String, Object>> list(Principal actor, @PathVariable UUID organizationId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) TaskMode mode,
            @RequestParam(required = false) TaskStatus status) {
        access.require(actor.getName(), organizationId, Permission.READ);
        return queries.list(organizationId, search, mode, status);
    }

    @GetMapping("/tasks/{taskId}")
    Map<String, Object> detail(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, Permission.READ);
        return queries.find(organizationId, taskId);
    }
}
