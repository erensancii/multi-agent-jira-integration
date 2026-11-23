package com.agentcontrol.app.task.api;

import com.agentcontrol.app.task.application.DemoTasks;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class DemoTaskApi {
    private final DemoTasks tasks;

    DemoTaskApi(DemoTasks tasks) {
        this.tasks = tasks;
    }

    @PostMapping("/{organizationId}/demo")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> demo(Principal actor, @PathVariable UUID organizationId) {
        return tasks.run(actor.getName(), organizationId);
    }
}
