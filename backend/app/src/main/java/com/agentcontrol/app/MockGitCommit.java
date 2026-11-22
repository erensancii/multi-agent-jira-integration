package com.agentcontrol.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class MockGitCommit {
    private static final String BEFORE = "Pending documentation";
    private static final String AFTER = "Updated documentation";
    private static final Set<String> PROCESS_ENV = Set.of(
            "PATH", "SYSTEMROOT", "WINDIR", "COMSPEC", "TMP", "TEMP", "TMPDIR", "LANG");
    private final String executable;

    MockGitCommit(@Value("${agentcontrol.worker.git-executable}") String executable) {
        this.executable = executable;
    }

    Result create(String approvedDiff) throws IOException, InterruptedException {
        if (!("-" + BEFORE + "\n+" + AFTER).equals(approvedDiff)) {
            throw new IOException("Unexpected mock fixture diff");
        }

        Path workspace = Files.createTempDirectory("agentcontrol-git-");
        try {
            Path repository = Files.createDirectory(workspace.resolve("repository"));
            Path template = Files.createDirectory(workspace.resolve("empty-template"));
            run(workspace, repository, "init", "--quiet", "--object-format=sha1", "--initial-branch=main",
                    "--template=" + template);
            Path readme = repository.resolve("README.md");
            Files.writeString(readme, BEFORE + "\n");
            run(workspace, repository, "add", "--", "README.md");
            run(workspace, repository, "commit", "--quiet", "-m", "Create example repository");
            Files.writeString(readme, AFTER + "\n");
            run(workspace, repository, "add", "--", "README.md");
            run(workspace, repository, "commit", "--quiet", "-m", "docs: update fixture README");
            String sha = run(workspace, repository, "rev-parse", "HEAD").strip();
            String patch = run(workspace, repository, "format-patch", "-1", "--stdout", "--no-signature", "--", "README.md");
            if (!sha.matches("[a-f0-9]{40}") || !patch.startsWith("From " + sha + " ")) {
                throw new IOException("Local Git returned an invalid patch");
            }
            return new Result(sha, patch);
        } finally {
            try (var entries = Files.walk(workspace)) {
                for (Path path : entries.sorted(Comparator.reverseOrder()).toList()) deleteGeneratedPath(path);
            }
        }
    }

    private static void deleteGeneratedPath(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (AccessDeniedException denied) {
            // Git for Windows writes object files with the DOS read-only attribute.
            var dos = Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (dos == null || !dos.readAttributes().isReadOnly()) throw denied;
            dos.setReadOnly(false);
            Files.deleteIfExists(path);
        }
    }

    private String run(Path workspace, Path repository, String... arguments) throws IOException, InterruptedException {
        var command = new ArrayList<>(List.of(executable, "-c", "user.name=AgentControl Fixture",
                "-c", "user.email=fixture@agentcontrol.invalid", "-c", "commit.gpgsign=false",
                "-c", "core.autocrlf=false", "-c", "core.hooksPath=" + workspace.resolve("empty-template")));
        command.addAll(List.of(arguments));
        Path output = workspace.resolve("git-output");
        var builder = new ProcessBuilder(command).directory(repository.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(output.toFile());
        var environment = builder.environment();
        environment.keySet().removeIf(key -> !PROCESS_ENV.contains(key.toUpperCase(Locale.ROOT)));
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", workspace.resolve("empty-config").toString());
        environment.put("GIT_TERMINAL_PROMPT", "0");
        Process process = builder.start();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Local Git command failed");
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        if (Files.size(output) > 16_384) throw new IOException("Git patch exceeded its size limit");
        return Files.readString(output, StandardCharsets.UTF_8);
    }

    record Result(String sha, String patch) {}
}
