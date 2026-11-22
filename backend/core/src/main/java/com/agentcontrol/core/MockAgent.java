package com.agentcontrol.core;

public final class MockAgent implements AgentRuntime {
    @Override
    public String proposeText(String original) {
        return original.replace("Pending", "Updated");
    }
}
