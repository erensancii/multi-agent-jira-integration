package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ArtifactReviewJpaRepository extends JpaRepository<ArtifactReviewEntity, ArtifactReviewEntity.Key> {
    @Query(value = """
                SELECT id, artifact_sha256, requested_by, requested_at, expires_at, decided_by, decided_at,
                    CASE WHEN status = 'PENDING' AND expires_at <= now() THEN 'EXPIRED' ELSE status END AS status
                FROM artifact_review WHERE organization_id = ?1 AND task_id = ?2
                ORDER BY requested_at DESC, id DESC LIMIT 50
                """, nativeQuery = true)
    List<Map<String, Object>> list(UUID organizationId, UUID taskId);

    @Query(value = """
                SELECT artifact_sha256 FROM engineering_task
                WHERE organization_id = ?1 AND id = ?2 AND status = 'COMPLETED' AND artifact_sha256 IS NOT NULL
                FOR NO KEY UPDATE
                """, nativeQuery = true)
    Optional<String> lockCompletedArtifact(UUID organizationId, UUID taskId);

    @Modifying
    @Query(value = """
                UPDATE artifact_review SET status = 'EXPIRED'
                WHERE organization_id = ?1 AND task_id = ?2 AND status = 'PENDING' AND expires_at <= now()
                """, nativeQuery = true)
    void expirePending(UUID organizationId, UUID taskId);

    @Modifying
    @Query(value = """
                INSERT INTO artifact_review (organization_id, task_id, id, artifact_sha256, requested_by)
                VALUES (?1, ?2, ?3, ?4, ?5)
                ON CONFLICT (organization_id, task_id) WHERE status = 'PENDING' DO NOTHING
                """, nativeQuery = true)
    void insertPending(UUID organizationId, UUID taskId, UUID id, String hash, String actor);

    @Query(value = """
                SELECT id, artifact_sha256, status, expires_at FROM artifact_review
                WHERE organization_id = ?1 AND task_id = ?2 AND status = 'PENDING'
                """, nativeQuery = true)
    Map<String, Object> pending(UUID organizationId, UUID taskId);

    @Query(value = """
                SELECT id FROM engineering_task WHERE organization_id = ?1 AND id = ?2 FOR NO KEY UPDATE
                """, nativeQuery = true)
    Optional<UUID> lockTask(UUID organizationId, UUID taskId);

    @Modifying
    @Query(value = """
                UPDATE artifact_review SET status = ?1, decided_by = ?2, decided_at = now()
                WHERE organization_id = ?3 AND task_id = ?4 AND id = ?5 AND artifact_sha256 = ?6
                    AND status = 'PENDING' AND expires_at > now()
                    AND (NOT ?7 OR requested_by <> ?2)
                """, nativeQuery = true)
    int decide(String status, String actor, UUID organizationId, UUID taskId, UUID reviewId, String hash,
               boolean distinctReviewer);
}
