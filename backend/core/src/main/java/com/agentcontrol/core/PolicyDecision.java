package com.agentcontrol.core;

import java.util.Collection;
import java.util.Comparator;

public enum PolicyDecision {
    ALLOW, REQUIRE_APPROVAL, DENY;

    public static PolicyDecision resolve(Collection<PolicyDecision> matchingRules) {
        return matchingRules.stream().max(Comparator.naturalOrder()).orElse(DENY);
    }
}
