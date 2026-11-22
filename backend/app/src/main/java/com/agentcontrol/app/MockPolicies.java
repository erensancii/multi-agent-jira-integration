package com.agentcontrol.app;

import com.agentcontrol.core.PolicyDecision;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class MockPolicies {
    private final JdbcTemplate db;

    MockPolicies(JdbcTemplate db) {
        this.db = db;
    }

    Evaluation evaluate(UUID organizationId) {
        return db.query("""
                SELECT id, policy_version, value FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = 'RUN_MOCK'
                FOR SHARE
                """, (row, index) -> new Evaluation(PolicyDecision.valueOf(row.getString("value")),
                row.getObject("id", UUID.class), row.getInt("policy_version")), organizationId)
                .stream().findFirst().orElseGet(() -> new Evaluation(PolicyDecision.DENY, null, null));
    }

    record Evaluation(PolicyDecision decision, UUID policyId, Integer version) {}
}
