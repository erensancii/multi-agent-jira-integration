package com.agentcontrol.app.task.api;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.PROPOSE;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.REVIEW;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.task.application.ArtifactReviews;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class TaskArtifactReviewApi {
    private final OrganizationAccess access;
    private final ArtifactReviews reviews;

    TaskArtifactReviewApi(OrganizationAccess access, ArtifactReviews reviews) {
        this.access = access;
        this.reviews = reviews;
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/reviews")
    List<Map<String, Object>> reviews(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return reviews.list(organizationId, taskId);
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/reviews")
    Map<String, Object> requestReview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        return reviews.request(organizationId, taskId, actor.getName());
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/reviews/{reviewId}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decideReview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                      @PathVariable UUID reviewId, @Valid @RequestBody ReviewDecisionInput input) {
        access.require(actor.getName(), organizationId, REVIEW);
        reviews.decide(organizationId, taskId, reviewId, input.artifactSha256(), input.decision().name(),
                actor.getName());
    }

    enum ReviewDecision { APPROVED, REJECTED }
    record ReviewDecisionInput(@NotNull @Pattern(regexp = "[a-f0-9]{64}") String artifactSha256,
                               @NotNull ReviewDecision decision) {}
}
