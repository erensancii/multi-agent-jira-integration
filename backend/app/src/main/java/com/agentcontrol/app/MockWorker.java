package com.agentcontrol.app;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "agentcontrol.worker.enabled", havingValue = "true")
class MockWorker {
    static final String AUDIT_ACTOR = "system:mock-worker";

    private final JiraTaskAssignment assignment;
    private final MockTaskExecution execution;

    MockWorker(JiraTaskAssignment assignment, MockTaskExecution execution) {
        this.assignment = assignment;
        this.execution = execution;
    }

    @Scheduled(fixedDelay = 1000)
    void tick() {
        execution.completeNext();
        assignment.assignNext();
    }
}
