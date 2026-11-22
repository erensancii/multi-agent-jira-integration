package com.agentcontrol.app;

import com.agentcontrol.core.DocumentationProposal;
import com.agentcontrol.core.ExecutionArtifact;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class VerifiedReadmeProposal {
    static final int REVIEW_VERSION = 2;

    private VerifiedReadmeProposal() {}

    static void requireSource(String content, String gitBlobSha) {
        if (!GitHubTextBlob.gitHash(content.getBytes(StandardCharsets.UTF_8)).equals(gitBlobSha)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Pinned README failed Git blob verification");
        }
    }

    static ExecutionArtifact require(String source, String gitBlobSha, String proposed, String artifactSha) {
        requireSource(source, gitBlobSha);
        try {
            var artifact = new ExecutionArtifact(proposed, artifactSha);
            DocumentationProposal.verify(source, artifact);
            return artifact;
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "README proposal failed content verification");
        }
    }
}
