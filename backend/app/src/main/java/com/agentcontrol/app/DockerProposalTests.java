package com.agentcontrol.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Runs the Maven test lifecycle in a pre-provisioned image with cached dependencies. */
final class DockerProposalTests {
    private static final String IMAGE = "agentcontrol-proposal-maven:local";
    private static final int TIMEOUT_SECONDS = 120;

    Result run(Path checkout) throws IOException, InterruptedException {
        if (!Files.isRegularFile(checkout.resolve("pom.xml"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A root Maven project is required for this test runner");
        }
        String container = "agentcontrol-proposal-" + UUID.randomUUID();
        var archive = new ProcessBuilder("tar", "--exclude=./.git", "-cf", "-", "-C", checkout.toString(), ".")
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        var docker = quiet(command(container));
        List<Process> pipeline = ProcessBuilder.startPipeline(List.of(archive, docker));
        Process tar = pipeline.getFirst();
        Process test = pipeline.getLast();
        try {
            if (!test.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) return Result.TIMED_OUT;
            if (!tar.waitFor(2, TimeUnit.SECONDS) || tar.exitValue() != 0) return Result.UNAVAILABLE;
            return switch (test.exitValue()) {
                case 0 -> Result.PASSED;
                case 42 -> Result.FAILED;
                default -> Result.UNAVAILABLE;
            };
        } finally {
            for (Process process : pipeline) {
                if (process.isAlive()) process.destroyForcibly();
            }
            remove(container);
        }
    }

    static List<String> command(String name) {
        return List.of("docker", "run", "--rm", "--pull", "never", "--name", name, "--network", "none",
                "--read-only", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--user", "65534:65534", "--pids-limit", "128", "--memory", "768m", "--cpus", "1",
                "--tmpfs", "/work:rw,nosuid,nodev,size=384m,uid=65534,gid=65534,mode=0700",
                "--tmpfs", "/tmp:rw,nosuid,nodev,size=64m,mode=1777", "--log-driver", "none",
                "-i", "--entrypoint", "/bin/sh", IMAGE, "-c",
                "mkdir /work/project && cp -R /opt/maven-cache /work/cache && cd /work/project && tar -xf - || exit 43; "
                        + "mvn -B -o -ntp -Dmaven.repo.local=/work/cache test || exit 42");
    }

    private static ProcessBuilder quiet(List<String> command) {
        return new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
    }

    private static void remove(String name) {
        boolean interrupted = Thread.interrupted();
        try {
            Process cleanup = quiet(List.of("docker", "rm", "-f", name)).start();
            try {
                if (!cleanup.waitFor(3, TimeUnit.SECONDS)) cleanup.destroyForcibly();
            } catch (InterruptedException failure) {
                cleanup.destroyForcibly();
                interrupted = true;
            }
        } catch (IOException unavailable) {
            // Docker is unavailable. The container was also started with --rm.
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    enum Result { PASSED, FAILED, TIMED_OUT, UNAVAILABLE }
}
