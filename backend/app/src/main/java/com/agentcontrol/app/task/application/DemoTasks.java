package com.agentcontrol.app.task.application;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.PROPOSE;

import com.agentcontrol.app.FixtureExecution;
import com.agentcontrol.app.MockPolicies;
import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.organization.persistence.JpaOrganizationConfigurations;
import com.agentcontrol.app.task.persistence.EngineeringTaskJpaRepository;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DemoTasks {
    private final EngineeringTaskJpaRepository tasks;
    private final JpaOrganizationConfigurations configurations;
    private final MockPolicies policies;
    private final FixtureExecution fixture;
    private final OrganizationAccess access;

    DemoTasks(EngineeringTaskJpaRepository tasks, JpaOrganizationConfigurations configurations, MockPolicies policies,
              FixtureExecution fixture, OrganizationAccess access) {
        this.tasks = tasks;
        this.configurations = configurations;
        this.policies = policies;
        this.fixture = fixture;
        this.access = access;
    }

    @Transactional
    public Map<String, Object> run(String actor, UUID organizationId) {
        access.require(actor, organizationId, PROPOSE);
        var agent = configurations.activeMockDeveloper(organizationId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Configure an active developer agent before starting a demo."));
        var policy = policies.evaluate(organizationId);
        var run = fixture.run(true, policy.decision());
        var outcome = run.outcome();
        var result = outcome.result();
        var artifact = run.artifact();
        String status = outcome.status().name();
        UUID id = UUID.randomUUID();
        tasks.recordDemo(organizationId, id, status, outcome.decision().name(),
                artifact == null ? null : artifact.content(), result == null ? null : result.fixturePassed(),
                agent.id(), agent.name(), policy.policyId(), policy.version(), artifact == null ? null : artifact.sha256());
        fixture.record(organizationId, id, run);
        return Map.of("id", id, "status", status, "mode", "MOCK");
    }
}
