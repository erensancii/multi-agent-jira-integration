package com.agentcontrol.app.task.application;

import com.agentcontrol.app.MockPolicies;
import com.agentcontrol.app.task.persistence.ArtifactReviewStore;
import com.agentcontrol.app.task.persistence.EngineeringTaskEntity;
import com.agentcontrol.app.task.persistence.EngineeringTaskJpaRepository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ArtifactReviews {
    private final ArtifactReviewStore store;

    private final MockPolicies policies;
    private final EngineeringTaskJpaRepository tasks;

    ArtifactReviews(ArtifactReviewStore store, MockPolicies policies, EngineeringTaskJpaRepository tasks) {
        this.store = store;
        this.policies = policies;
        this.tasks = tasks;
    }

    public List<Map<String, Object>> list(UUID organizationId, UUID taskId) {
        if (!tasks.existsById(new EngineeringTaskEntity.Key(organizationId, taskId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        return store.list(organizationId, taskId);
    }

    @Transactional
    public Map<String, Object> request(UUID organizationId, UUID taskId, String actor) {
        String hash = store.lockCompletedArtifact(organizationId, taskId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Completed task with an artifact not found"));
        return store.openReview(organizationId, taskId, hash, actor);
    }

    @Transactional
    public void decide(UUID organizationId, UUID taskId, UUID reviewId, String hash, String status, String actor) {
        // Keep request creation and decisions ordered on the same task, including under retries.
        if (!store.lockTask(organizationId, taskId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        boolean distinctReviewer = "APPROVED".equals(status) && policies.requiresDistinctReviewer(organizationId);
        if (!store.decide(organizationId, taskId, reviewId, hash, status, actor, distinctReviewer)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Review expired, finalized, artifact hash mismatched, or requires a different reviewer");
        }
    }
}
