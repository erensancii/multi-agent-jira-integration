package com.agentcontrol.app.organization.persistence;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrganizationAuditStore {
    private final JdbcTemplate db;

    OrganizationAuditStore(JdbcTemplate db) {
        this.db = db;
    }

    public void record(UUID organizationId, String actor, String type, String target, String outcome) {
        db.update("""
                INSERT INTO organization_change_event (organization_id, actor, event_type, target_id, outcome)
                VALUES (?, ?, ?, ?, ?)
                """, organizationId, actor, type, target, outcome);
    }

    public List<Map<String, Object>> recent(UUID organizationId) {
        return db.queryForList("""
                SELECT actor, event_type, target_id, outcome, occurred_at
                FROM organization_audit_event WHERE organization_id = ?
                ORDER BY occurred_at DESC, event_type, target_id LIMIT 100
                """, organizationId);
    }

    public List<Event> page(UUID organizationId, String eventType, String actor, OffsetDateTime before,
                            String beforeKey, int limit) {
        var sql = new StringBuilder("""
                SELECT event_key, actor, event_type, target_id, outcome, occurred_at
                FROM organization_audit_event WHERE organization_id = ?
                """);
        var args = new ArrayList<Object>();
        args.add(organizationId);
        if (eventType != null && !eventType.isBlank()) {
            sql.append(" AND event_type = ?");
            args.add(eventType);
        }
        if (actor != null && !actor.isBlank()) {
            sql.append(" AND actor = ?");
            args.add(actor);
        }
        if (before != null) {

            sql.append(" AND (occurred_at, event_key) < (?, ?)");
            args.add(before);
            args.add(beforeKey);
        }
        sql.append(" ORDER BY occurred_at DESC, event_key DESC LIMIT ?");
        args.add(limit);
        return db.query(sql.toString(), (row, index) -> new Event(row.getString("event_key"),
                row.getString("actor"), row.getString("event_type"), row.getString("target_id"),
                row.getString("outcome"), row.getObject("occurred_at", OffsetDateTime.class)), args.toArray());
    }

    public record Event(String eventKey, String actor, String eventType, String targetId, String outcome,
                 OffsetDateTime occurredAt) {}
}
