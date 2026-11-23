package com.agentcontrol.app;

import com.agentcontrol.core.PolicyDecision;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class MockPolicies {
    static final String JIRA_EXECUTION_NOT_PAUSED = """
            NOT EXISTS (
                SELECT 1 FROM organization_configuration pause
                WHERE pause.organization_id = t.organization_id AND pause.kind = 'policies'
                    AND pause.name = 'PAUSE_JIRA_EXECUTION' AND pause.value = 'ALLOW'
            )
            """;
    private final JdbcTemplate db;

    MockPolicies(JdbcTemplate db) {
        this.db = db;
    }

    public Evaluation evaluate(UUID organizationId) {
        return db.query("""
                SELECT id, policy_version, value FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = 'RUN_MOCK'
                FOR SHARE
                """, (row, index) -> new Evaluation(PolicyDecision.valueOf(row.getString("value")),
                row.getObject("id", UUID.class), row.getInt("policy_version")), organizationId)
                .stream().findFirst().orElseGet(() -> new Evaluation(PolicyDecision.DENY, null, null));
    }

    public boolean requiresDistinctReviewer(UUID organizationId) {
        return db.queryForList("""
                SELECT value FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = 'SELF_APPROVE_MOCK_RESULT'
                FOR SHARE
                """, String.class, organizationId).stream().findFirst()
                .filter(value -> !"ALLOW".equals(value)).isPresent();
    }


    Optional<PolicyRevision> reviewHandoff(UUID organizationId) {
        return enabledPolicy(organizationId, "RUN_MOCK_HANDOFF");
    }

    Optional<PolicyRevision> readinessGate(UUID organizationId) {
        return enabledPolicy(organizationId, "REQUIRE_READY_JIRA_TASK");
    }

    boolean jiraExecutionPaused(UUID organizationId) {
        return enabledPolicy(organizationId, "PAUSE_JIRA_EXECUTION").isPresent();
    }

    Optional<PolicyRevision> acceptanceEvidencePolicy(UUID organizationId) {
        return enabledPolicy(organizationId, "REQUIRE_JIRA_ACCEPTANCE_EVIDENCE");
    }

    private Optional<PolicyRevision> enabledPolicy(UUID organizationId, String action) {
        return db.query("""
                SELECT id, policy_version FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = ? AND value = 'ALLOW'
                FOR SHARE
                """, (row, index) -> new PolicyRevision(row.getObject("id", UUID.class), row.getInt("policy_version")),
                organizationId, action).stream().findFirst();
    }

    record PolicyRevision(UUID id, int version) {}


    public record Evaluation(PolicyDecision decision, UUID policyId, Integer version) {}
}
