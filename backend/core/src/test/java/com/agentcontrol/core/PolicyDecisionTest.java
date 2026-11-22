package com.agentcontrol.core;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PolicyDecisionTest {
    @Test
    void defaultsToDenyWithoutMatchingRules() {
        assertEquals(PolicyDecision.DENY, PolicyDecision.resolve(List.of()));
    }

    @Test
    void denyOverridesApprovalAndAllow() {
        assertEquals(PolicyDecision.DENY, PolicyDecision.resolve(
                List.of(PolicyDecision.ALLOW, PolicyDecision.DENY, PolicyDecision.REQUIRE_APPROVAL)));
    }

    @Test
    void approvalOverridesAllow() {
        assertEquals(PolicyDecision.REQUIRE_APPROVAL, PolicyDecision.resolve(
                List.of(PolicyDecision.ALLOW, PolicyDecision.REQUIRE_APPROVAL)));
    }
}
