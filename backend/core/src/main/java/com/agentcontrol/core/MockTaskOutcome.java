package com.agentcontrol.core;

import java.util.function.BiPredicate;

public record MockTaskOutcome(Status status, PolicyDecision decision, Result result) {
    public enum Status { BLOCKED, COMPLETED, FAILED }
    public enum Checks { QA_FAILED, REVIEW_FAILED, SECURITY_FAILED, PASSED }

    public record Result(String diff, Checks checks) {
        public boolean fixturePassed() {
            return checks == Checks.PASSED;
        }
    }

    public static MockTaskOutcome evaluate(boolean repositoryAllowed, PolicyDecision policy, AgentRuntime runtime) {
        return evaluate(repositoryAllowed, policy, runtime, ReviewStage::passes);
    }

    public static MockTaskOutcome evaluate(boolean repositoryAllowed, PolicyDecision policy, AgentRuntime runtime,
            BiPredicate<ReviewStage, String> review) {
        PolicyDecision decision = repositoryAllowed ? policy : PolicyDecision.DENY;
        if (decision != PolicyDecision.ALLOW) {
            return new MockTaskOutcome(Status.BLOCKED, decision, null);
        }

        String original = "Pending documentation";
        String revised = runtime.proposeText(original);
        Checks checks = check(revised, review);
        String visibleRevision = revised.codePoints().anyMatch(Character::isISOControl) ? "[redacted]" : revised;
        var result = new Result("-" + original + "\n+" + visibleRevision, checks);
        return new MockTaskOutcome(result.fixturePassed() ? Status.COMPLETED : Status.FAILED, decision, result);
    }

    private static Checks check(String revised, BiPredicate<ReviewStage, String> review) {
        for (ReviewStage stage : ReviewStage.values()) {
            if (!review.test(stage, revised)) return stage.failure;
        }
        return Checks.PASSED;
    }

    public enum ReviewStage {
        QA(Checks.QA_FAILED),
        CODE_REVIEW(Checks.REVIEW_FAILED),
        SECURITY(Checks.SECURITY_FAILED);

        private final Checks failure;

        ReviewStage(Checks failure) {
            this.failure = failure;
        }

        public boolean passes(String revised) {
            return switch (this) {
                case QA -> "Updated documentation".equals(revised.strip());
                case CODE_REVIEW -> !revised.startsWith(" ") && !revised.endsWith(" ")
                        && revised.lines().count() == 1
                        && ("Updated documentation".equals(revised) || revised.codePoints().anyMatch(Character::isISOControl));
                case SECURITY -> revised.codePoints().noneMatch(Character::isISOControl);
            };
        }
    }
}
