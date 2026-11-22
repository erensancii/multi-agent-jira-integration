package com.agentcontrol.core;

public record MockTaskOutcome(Status status, PolicyDecision decision, Result result) {
    public enum Status { BLOCKED, COMPLETED, FAILED }
    public record Result(String diff, boolean fixturePassed) {}

    public static MockTaskOutcome evaluate(boolean repositoryAllowed, PolicyDecision policy, AgentRuntime runtime) {
        PolicyDecision decision = repositoryAllowed ? policy : PolicyDecision.DENY;
        if (decision != PolicyDecision.ALLOW) {
            return new MockTaskOutcome(Status.BLOCKED, decision, null);
        }

        String original = "Pending documentation";
        String revised = runtime.proposeText(original);
        boolean passed = "Updated documentation".equals(revised);
        var result = new Result("-" + original + "\n+" + revised, passed);
        return new MockTaskOutcome(passed ? Status.COMPLETED : Status.FAILED, decision, result);
    }
}
