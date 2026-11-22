package com.agentcontrol.app;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class OrganizationAudit {
    private final JdbcTemplate db;

    OrganizationAudit(JdbcTemplate db) {
        this.db = db;
    }

    void record(UUID organizationId, String actor, String type, String target, String outcome) {
        db.update("""
                INSERT INTO organization_change_event (organization_id, actor, event_type, target_id, outcome)
                VALUES (?, ?, ?, ?, ?)
                """, organizationId, actor, type, target, outcome);
    }

    List<Map<String, Object>> recent(UUID organizationId) {
        return db.queryForList("""
                SELECT actor, event_type, target_id, outcome, occurred_at
                FROM organization_audit_event WHERE organization_id = ?
                ORDER BY occurred_at DESC, event_type, target_id LIMIT 100
                """, organizationId);
    }
}
