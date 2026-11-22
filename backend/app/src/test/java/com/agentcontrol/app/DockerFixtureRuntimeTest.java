package com.agentcontrol.app;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

class DockerFixtureRuntimeTest {
    @Test
    void usesRestrictedContainerWithoutMountsOrForwardedEnvironment() {
        List<String> command = DockerFixtureRuntime.command("fixture-test");
        assertTrue(command.containsAll(List.of("--rm", "--read-only", "--cap-drop", "ALL",
                "--pids-limit", "--memory", "--cpus", "--network", "none", "no-new-privileges", "65534:65534",
                "--tmpfs", "/work:rw,nosuid,nodev,noexec,size=8m,uid=65534,gid=65534,mode=0700")));
        assertFalse(command.stream().anyMatch(List.of("-v", "--volume", "--mount", "-e", "--env", "--privileged")::contains));
        assertEquals(DockerFixtureRuntime.IMAGE, command.getLast());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_DOCKER", matches = "true")
    void transformsFixtureInDocker() {
        assertEquals("Updated documentation", new DockerFixtureRuntime().proposeText("Pending documentation"));
    }
}
