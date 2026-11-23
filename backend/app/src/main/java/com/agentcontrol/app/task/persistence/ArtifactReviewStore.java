package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ArtifactReviewStore {
    private final ArtifactReviewJpaRepository reviews;

    ArtifactReviewStore(ArtifactReviewJpaRepository reviews) {
        this.reviews = reviews;
    }

    public List<Map<String, Object>> list(UUID organizationId, UUID taskId) {
        return reviews.list(organizationId, taskId);
    }

    public Optional<String> lockCompletedArtifact(UUID organizationId, UUID taskId) {
        return reviews.lockCompletedArtifact(organizationId, taskId);
    }

    public Map<String, Object> openReview(UUID organizationId, UUID taskId, String hash, String actor) {
        reviews.expirePending(organizationId, taskId);
        reviews.insertPending(organizationId, taskId, UUID.randomUUID(), hash, actor);
        return reviews.pending(organizationId, taskId);
    }

    public boolean lockTask(UUID organizationId, UUID taskId) {
        return reviews.lockTask(organizationId, taskId).isPresent();
    }

    public boolean decide(UUID organizationId, UUID taskId, UUID reviewId, String hash, String status, String actor,
                          boolean distinctReviewer) {
        return reviews.decide(status, actor, organizationId, taskId, reviewId, hash, distinctReviewer) != 0;
    }
}
