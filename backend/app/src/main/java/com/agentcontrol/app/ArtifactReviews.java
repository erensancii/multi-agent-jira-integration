package com.agentcontrol.app;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class ArtifactReviews {
    private final JdbcTemplate db;

    ArtifactReviews(JdbcTemplate db) {
        this.db = db;
    }

    List<Map<String, Object>> list(UUID organizationId, UUID taskId) {
        if (db.queryForList("SELECT id FROM engineering_task WHERE organization_id = ? AND id = ?",
                UUID.class, organizationId, taskId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        return db.queryForList("""
                SELECT id, artifact_sha256, requested_by, requested_at, expires_at, decided_by, decided_at,
                    CASE WHEN status = 'PENDING' AND expires_at <= now() THEN 'EXPIRED' ELSE status END AS status
                FROM artifact_review WHERE organization_id = ? AND task_id = ?
                ORDER BY requested_at DESC, id DESC LIMIT 50
                """, organizationId, taskId);
    }

    @Transactional
    public Map<String, Object> request(UUID organizationId, UUID taskId, String actor) {
        String hash = db.queryForList("""
                SELECT artifact_sha256 FROM engineering_task
                WHERE organization_id = ? AND id = ? AND status = 'COMPLETED' AND artifact_sha256 IS NOT NULL
                FOR NO KEY UPDATE
                """, String.class, organizationId, taskId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Completed task with an artifact not found"));
        db.update("""
                UPDATE artifact_review SET status = 'EXPIRED'
                WHERE organization_id = ? AND task_id = ? AND status = 'PENDING' AND expires_at <= now()
                """, organizationId, taskId);
        db.update("""
                INSERT INTO artifact_review (organization_id, task_id, id, artifact_sha256, requested_by)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id) WHERE status = 'PENDING' DO NOTHING
                """, organizationId, taskId, UUID.randomUUID(), hash, actor);
        return db.queryForMap("""
                SELECT id, artifact_sha256, status, expires_at FROM artifact_review
                WHERE organization_id = ? AND task_id = ? AND status = 'PENDING'
                """, organizationId, taskId);
    }

    @Transactional
    public void decide(UUID organizationId, UUID taskId, UUID reviewId, String hash, String status, String actor) {
        // Keep request creation and decisions ordered on the same task, including under retries.
        if (db.queryForList("""
                SELECT id FROM engineering_task WHERE organization_id = ? AND id = ? FOR NO KEY UPDATE
                """, UUID.class, organizationId, taskId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        if (db.update("""
                UPDATE artifact_review SET status = ?, decided_by = ?, decided_at = now()
                WHERE organization_id = ? AND task_id = ? AND id = ? AND artifact_sha256 = ?
                    AND status = 'PENDING' AND expires_at > now()
                """, status, actor, organizationId, taskId, reviewId, hash) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Review expired, finalized, or artifact hash mismatched");
        }
    }
}
