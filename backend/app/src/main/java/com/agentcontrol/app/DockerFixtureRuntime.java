package com.agentcontrol.app;

import com.agentcontrol.core.AgentRuntime;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class DockerFixtureRuntime implements AgentRuntime {
    static final String IMAGE = "agentcontrol-fixture:local";
    private static final int OUTPUT_LIMIT = 4096;
    private static final int CONTAINER_TIMEOUT_SECONDS = 30;
    private static final Logger LOG = LoggerFactory.getLogger(DockerFixtureRuntime.class);

    @Override
    public String proposeText(String original) {
        String name = "agentcontrol-fixture-" + UUID.randomUUID();
        Process process = null;
        boolean succeeded = false;
        try {
            process = new ProcessBuilder(command(name)).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try (var input = process.getOutputStream()) {
                input.write((original + "\n").getBytes(StandardCharsets.UTF_8));
            }
            var stdout = process.getInputStream();
            var output = new FutureTask<>(() -> {
                try (stdout) {
                    return stdout.readNBytes(OUTPUT_LIMIT + 1);
                }
            });
            Thread.startVirtualThread(output);
            if (!process.waitFor(CONTAINER_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw failure(name, "Docker CLI timed out");
            }
            if (process.exitValue() != 0) {
                throw failure(name, "Docker CLI exited with code " + process.exitValue());
            }
            byte[] bytes = output.get(1, TimeUnit.SECONDS);
            if (bytes.length > OUTPUT_LIMIT) {
                throw failure(name, "Fixture output exceeded the limit");
            }
            succeeded = true;
            return new String(bytes, StandardCharsets.UTF_8).replaceFirst("\\r?\\n$", "");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw failure(name, "Fixture execution was interrupted");
        } catch (IOException | ExecutionException | TimeoutException failed) {
            throw failure(name, "Fixture execution failed with " + failed.getClass().getSimpleName());
        } finally {
            if (!succeeded && process != null) {
                if (process.isAlive()) process.destroyForcibly();
                removeContainer(name);
            }
        }
    }

    private static SandboxFailure failure(String name, String reason) {
        LOG.warn("Fixture container {} failed: {}", name, reason);
        return new SandboxFailure();
    }

    static List<String> command(String name) {
        return List.of("docker", "run", "--rm", "--pull", "never", "--name", name,
                "--network", "none", "--read-only", "--cap-drop", "ALL",
                "--tmpfs", "/work:rw,nosuid,nodev,noexec,size=8m,uid=65534,gid=65534,mode=0700",
                "--security-opt", "no-new-privileges", "--user", "65534:65534",
                "--pids-limit", "16", "--memory", "32m", "--cpus", "0.25", "--log-driver", "none",
                "-i", IMAGE);
    }

    private static void removeContainer(String name) {
        try {
            Process cleanup = new ProcessBuilder("docker", "rm", "-f", name)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!cleanup.waitFor(3, TimeUnit.SECONDS)) cleanup.destroyForcibly();
        } catch (IOException unavailable) {
            // A failed Docker CLI invocation cannot be retried from this execution.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    static final class SandboxFailure extends RuntimeException {}
}
