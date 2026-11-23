package com.agentcontrol.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MockTaskOutcomeTest {
    @Test
    void revokedRepositoryGrantBlocksExecutionEvenWhenPolicyAllowsIt() {
        var outcome = MockTaskOutcome.evaluate(false, PolicyDecision.ALLOW, new MockAgent());
        assertEquals("BLOCKED", outcome.status().name());
        assertEquals(PolicyDecision.DENY, outcome.decision());
        assertNull(outcome.result());
    }

    @Test
    void approvalAndDenialPreventMockExecution() {
        for (var decision : new PolicyDecision[]{PolicyDecision.REQUIRE_APPROVAL, PolicyDecision.DENY}) {
            var outcome = MockTaskOutcome.evaluate(true, decision, new MockAgent());
            assertEquals("BLOCKED", outcome.status().name());
            assertEquals(decision, outcome.decision());
            assertNull(outcome.result());
        }
    }

    @Test
    void authorizedExecutionReturnsTheFixtureResult() {
        var outcome = MockTaskOutcome.evaluate(true, PolicyDecision.ALLOW, new MockAgent());
        assertEquals("COMPLETED", outcome.status().name());
        assertTrue(outcome.result().fixturePassed());
        assertEquals(MockTaskOutcome.Checks.PASSED, outcome.result().checks());
        assertTrue(outcome.result().diff().contains("+Updated documentation"));
    }
}
