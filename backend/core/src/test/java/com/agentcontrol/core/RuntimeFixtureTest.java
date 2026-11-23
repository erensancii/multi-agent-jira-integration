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
        assertEquals(MockTaskOutcome.Checks.QA_FAILED, outcome.result().checks());
    }

    @Test
    void rejectsNoncanonicalFormattingAndRedactsControlCharacters() {
        var review = MockTaskOutcome.evaluate(true, PolicyDecision.ALLOW, input -> "Updated documentation ");
        assertEquals(MockTaskOutcome.Checks.REVIEW_FAILED, review.result().checks());
        assertEquals(MockTaskOutcome.Status.FAILED, review.status());

        var security = MockTaskOutcome.evaluate(true, PolicyDecision.ALLOW, input -> "Updated documentation\t");
        assertEquals(MockTaskOutcome.Checks.SECURITY_FAILED, security.result().checks());
        assertEquals(MockTaskOutcome.Status.FAILED, security.status());
        assertTrue(security.result().diff().endsWith("+[redacted]"));
    }

    @Test
    void authorizationFailureDoesNotInvokeTheRuntime() {
        var outcome = MockTaskOutcome.evaluate(false, PolicyDecision.ALLOW,
                input -> fail("Runtime invoked without repository access"));
        assertEquals(MockTaskOutcome.Status.BLOCKED, outcome.status());
    }
}
