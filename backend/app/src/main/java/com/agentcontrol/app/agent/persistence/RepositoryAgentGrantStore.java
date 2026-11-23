package com.agentcontrol.app.agent.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RepositoryAgentGrantStore {
    private final JdbcTemplate db;

    RepositoryAgentGrantStore(JdbcTemplate db) {
        this.db = db;
    }

    public List<Map<String, Object>> grants(UUID organizationId) {
        return db.queryForList("""
                SELECT repository_id, agent_id, read_source, run_fixture FROM repository_agent_grant
                WHERE organization_id = ? ORDER BY repository_id, agent_id
                """, organizationId);
    }

    public boolean grant(UUID organizationId, UUID repositoryId, UUID agentId) {
        return db.queryForObject("""
                WITH eligible AS (
                    SELECT r.organization_id, r.id AS repository_id, a.id AS agent_id
                    FROM organization_configuration r
                    JOIN organization_configuration a ON a.organization_id = r.organization_id
                    WHERE r.organization_id = ? AND r.kind = 'repositories' AND r.id = ?
                        AND a.kind = 'agents' AND a.id = ? AND a.value = 'MOCK'
                    FOR KEY SHARE OF r, a
                ), inserted AS (
                    INSERT INTO repository_agent_grant (organization_id, repository_id, agent_id)
                    SELECT organization_id, repository_id, agent_id FROM eligible
                    ON CONFLICT DO NOTHING
                )
                SELECT count(*) FROM eligible
                """, Integer.class, organizationId, repositoryId, agentId) > 0;
    }

    public boolean update(UUID organizationId, UUID repositoryId, UUID agentId, boolean readSource, boolean runFixture) {
        return db.update("""
                UPDATE repository_agent_grant SET read_source = ?, run_fixture = ?
                WHERE organization_id = ? AND repository_id = ? AND agent_id = ?
                """, readSource, runFixture, organizationId, repositoryId, agentId) == 1;
    }

    public void revoke(UUID organizationId, UUID repositoryId, UUID agentId) {
        db.update("""
                DELETE FROM repository_agent_grant WHERE organization_id = ? AND repository_id = ? AND agent_id = ?
                """, organizationId, repositoryId, agentId);
    }
}