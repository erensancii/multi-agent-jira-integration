package com.agentcontrol.app.task.api;

import com.agentcontrol.app.JiraTaskAssignment;
import com.agentcontrol.app.organization.application.OrganizationAccess;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.DISPATCH;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

@RestController
@RequestMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}", headers = "X-AgentControl=1")
class TaskLifecycleApi {
    private final OrganizationAccess access;
    private final JiraTaskAssignment assignment;

    TaskLifecycleApi(OrganizationAccess access, JiraTaskAssignment assignment) {
        this.access = access;
        this.assignment = assignment;
    }

    @PostMapping("/assign")
    Map<String, Object> assignTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                                  @RequestParam(required = false) UUID agentId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        return assignment.assign(organizationId, taskId, actor.getName(), agentId);
    }

    @PostMapping("/retry")
    Map<String, Object> retryTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        return assignment.retry(organizationId, taskId, actor.getName());
    }

    @PostMapping("/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        assignment.cancel(organizationId, taskId, actor.getName());
    }

    @GetMapping("/events")
    List<Map<String, Object>> taskEvents(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return assignment.events(organizationId, taskId);
    }
}
