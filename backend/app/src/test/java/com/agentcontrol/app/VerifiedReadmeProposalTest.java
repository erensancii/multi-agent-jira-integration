package com.agentcontrol.app;

import com.agentcontrol.core.DocumentationProposal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class VerifiedReadmeProposalTest {
    @Test
    void requiresBothThePinnedGitBlobAndTheApprovedArtifactHash() {
        String source = "hello\n";
        String blob = "ce013625030ba8dba906f756967f9e9ca394464a";
        var artifact = DocumentationProposal.appendSummary(source, "A small project with an example README.");
        assertEquals(artifact, VerifiedReadmeProposal.require(source, blob, artifact.content(), artifact.sha256()));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                VerifiedReadmeProposal.require(source, "0".repeat(40), artifact.content(), artifact.sha256())).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                VerifiedReadmeProposal.require(source, blob, artifact.content(), "0".repeat(64))).getStatusCode());
    }
}
