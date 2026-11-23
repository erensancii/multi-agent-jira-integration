package com.agentcontrol.app;

import com.agentcontrol.core.task.ProposalSourcePath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Applies a saved proposal to an exclusively owned, disposable checkout. */
final class CodeProposalWorkspace {
    private CodeProposalWorkspace() {}

    static void withAppliedCheckout(String git, Path mirror, String commit, String path,
                                    String original, String replacement, CheckoutAction action)
            throws IOException, InterruptedException {
        if (commit == null || !commit.matches("[a-f0-9]{40}")) {
            throw new IllegalArgumentException("Invalid proposal base commit");
        }
        Path source = mirror.toRealPath();
        if (!Files.isDirectory(source)) {
            throw new IOException("Repository mirror is unavailable");
        }
        Path workspace = Files.createTempDirectory("agentcontrol-proposal-");
        Path checkout = workspace.resolve("checkout");
        try {
            runGit(workspace, List.of(git, "-c", "protocol.file.allow=always", "clone",
                    "--no-local", "--no-checkout", "--no-tags", "--template=", "--",
                    source.toString(), checkout.toString()));
            runGit(checkout, List.of(git, "-c", "core.autocrlf=false", "-c", "core.hooksPath=" + workspace.resolve("hooks"),
                    "checkout", "--quiet", "--detach", commit));
            applyAtCommit(git, checkout, commit, path, original, replacement);
            action.run(checkout);
        } finally {
            try (var entries = Files.walk(workspace)) {
                for (Path entry : entries.sorted(Comparator.reverseOrder()).toList()) {
                    MockGitCommit.deleteGeneratedPath(entry);
                }
            }
        }
    }

    private static void runGit(Path directory, List<String> command) throws IOException, InterruptedException {
        var builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        configureGit(builder);
        Process process = builder.start();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Could not prepare the proposal checkout");
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    @FunctionalInterface
    interface CheckoutAction {
        void run(Path checkout) throws IOException, InterruptedException;
    }

    static void applyAtCommit(String git, Path checkout, String commit, String path, String original,
                              String replacement) throws IOException, InterruptedException {
        if (commit == null || !commit.matches("[a-f0-9]{40}")) {
            throw new IllegalArgumentException("Invalid proposal base commit");
        }
        if (!Files.isDirectory(checkout.resolve(".git"), LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(checkout, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A disposable Git checkout is required");
        }
        var builder = new ProcessBuilder(git, "rev-parse", "--verify", "HEAD^{commit}")
                .directory(checkout.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        configureGit(builder);
        Process process = builder.start();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Checkout commit could not be verified");
            }
            String actual = new String(process.getInputStream().readNBytes(64), StandardCharsets.US_ASCII).strip();
            if (!commit.equals(actual)) {
                throw new IOException("Checkout does not match the proposal base commit");
            }
            apply(checkout, path, original, replacement);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static void configureGit(ProcessBuilder builder) {
        var environment = builder.environment();
        environment.keySet().removeIf(key -> key.regionMatches(true, 0, "GIT_", 0, 4));
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null");
        environment.put("GIT_TERMINAL_PROMPT", "0");
        environment.put("GIT_ALLOW_PROTOCOL", "file");
    }

    static void apply(Path checkout, String path, String original, String replacement) throws IOException {
        if (!ProposalSourcePath.isValid(path)) {
            throw new IllegalArgumentException("Invalid proposal path");
        }
        if (!Files.isDirectory(checkout, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Proposal checkout is missing or unsafe");
        }
        Path target = checkout;
        String[] segments = path.split("/");
        for (int i = 0; i < segments.length - 1; i++) {
            target = target.resolve(segments[i]);
            if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Proposal path is missing or unsafe");
            }
        }
        target = target.resolve(segments[segments.length - 1]);
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Proposal file is missing or unsafe");
        }
        byte[] expected = original.getBytes(StandardCharsets.UTF_8);
        try (var input = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!Arrays.equals(expected, input.readNBytes(expected.length + 1))) {
                throw new IOException("Checkout file differs from the saved source");
            }
        }
        Files.writeString(target, replacement, StandardCharsets.UTF_8, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS);
    }
}
