package com.agentcontrol.app;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

class MockGitCommitTest {
    @Test
    void rejectsArtifactsOutsideTheFixedFixtureBeforeStartingGit() {
        var git = new MockGitCommit("git");
        assertThrows(IOException.class, () -> git.create("-old\n+unreviewed"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_GIT_EXECUTABLE", matches = ".+")
    void producesARealGitPatchForTheExactFixture() throws Exception {
        var git = new MockGitCommit(System.getenv("AGENTCONTROL_TEST_GIT_EXECUTABLE"));
        var commit = git.create("-Pending documentation\n+Updated documentation");
        assertTrue(commit.sha().matches("[a-f0-9]{40}"));
        assertTrue(commit.patch().startsWith("From " + commit.sha() + " "));
        assertTrue(commit.patch().contains("diff --git a/README.md b/README.md"));
        assertTrue(commit.patch().contains("\n-Pending documentation\n+Updated documentation\n"));
    }
}
