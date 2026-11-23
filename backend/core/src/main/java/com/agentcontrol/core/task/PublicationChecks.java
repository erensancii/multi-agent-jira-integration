package com.agentcontrol.core.task;

public record PublicationChecks(int total, int pending, int unsuccessful, int observed) {
    public enum State { NO_CHECKS, INCOMPLETE, UNSUCCESSFUL, PENDING, SUCCESS }

    public State state() {
        if (total == 0) return State.NO_CHECKS;
        if (unsuccessful > 0) return State.UNSUCCESSFUL;
        if (observed < total) return State.INCOMPLETE;
        if (pending > 0) return State.PENDING;
        return State.SUCCESS;
    }
}
