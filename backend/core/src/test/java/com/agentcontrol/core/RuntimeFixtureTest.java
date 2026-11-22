package com.agentcontrol.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeFixtureTest {
    @Test
    void validatesTheProposedContentIndependentlyFromTheAgent() {
        var outcome = MockTaskOutcome.evaluate(true, PolicyDecision.ALLOW, input -> "No change");
        assertEquals(MockTaskOutcome.Status.FAILED, outcome.status());
        assertFalse(outcome.result().fixturePassed());
        assertTrue(outcome.result().diff().endsWith("+No change"));
    }

    @Test
    void authorizationFailureDoesNotInvokeTheRuntime() {
        var outcome = MockTaskOutcome.evaluate(false, PolicyDecision.ALLOW,
                input -> fail("Runtime invoked without repository access"));
        assertEquals(MockTaskOutcome.Status.BLOCKED, outcome.status());
    }
}
