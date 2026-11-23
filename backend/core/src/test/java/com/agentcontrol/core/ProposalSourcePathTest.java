package com.agentcontrol.core.task;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProposalSourcePathTest {
    @Test
    void acceptsPortableRepositoryPaths() {
        assertTrue(ProposalSourcePath.isValid("src/main/java/Example.java"));
        assertTrue(ProposalSourcePath.isValid("README.md"));
    }

    @Test
    void rejectsPathsThatResolveDifferentlyOnWindows() {
        assertFalse(ProposalSourcePath.isValid("src./Example.java"));
        assertFalse(ProposalSourcePath.isValid("src/Example.java."));
        assertFalse(ProposalSourcePath.isValid("src/CoM1.java"));
        assertFalse(ProposalSourcePath.isValid("LPT3/Example.java"));
        assertFalse(ProposalSourcePath.isValid("../Example.java"));
    }
}
