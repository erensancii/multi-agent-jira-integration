package com.agentcontrol.core.task;

import java.time.Duration;

public final class AutomaticProposalRecovery {
    public static final int MAX_ATTEMPTS = 3;
    public static final Duration MAX_RUNNING_TIME = Duration.ofMinutes(10);
    public static final Duration RETRY_DELAY = Duration.ofSeconds(30);
    public static final String INTERRUPTED = "WORKER_INTERRUPTED";

    private AutomaticProposalRecovery() {}
}
