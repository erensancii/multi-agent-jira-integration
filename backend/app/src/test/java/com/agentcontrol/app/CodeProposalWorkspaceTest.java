package com.agentcontrol.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class CodeProposalWorkspaceTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_GIT_EXECUTABLE", matches = ".+")
    void requiresThePinnedCommitEvenWhenTheFileIsUnchanged(@TempDir Path checkout) throws Exception {
        String git = System.getenv("AGENTCONTROL_TEST_GIT_EXECUTABLE");
        runGit(checkout, git, "init", "--object-format=sha1");
        Path file = Files.writeString(checkout.resolve("Example.java"), "class Example {}\n");
        runGit(checkout, git, "add", "Example.java");
        runGit(checkout, git, "commit", "-m", "Base");
        String base = runGit(checkout, git, "rev-parse", "HEAD");
        runGit(checkout, git, "commit", "--allow-empty", "-m", "Advance");
        String current = runGit(checkout, git, "rev-parse", "HEAD");
        var temporaryCheckout = new java.util.concurrent.atomic.AtomicReference<Path>();
        CodeProposalWorkspace.withAppliedCheckout(
                git, checkout, base, "Example.java", "class Example {}\n", "class Example { int n; }", copy -> {
                    temporaryCheckout.set(copy);
                    assertEquals("class Example { int n; }", Files.readString(copy.resolve("Example.java")));
                    assertEquals("class Example {}\n", Files.readString(file));
                });
        assertFalse(Files.exists(temporaryCheckout.get()));
        assertEquals(current, runGit(checkout, git, "rev-parse", "HEAD"));

        assertThrows(IOException.class, () -> CodeProposalWorkspace.applyAtCommit(
                git, checkout, base, "Example.java", "class Example {}\n", "class Example { int n; }"));
        assertEquals("class Example {}\n", Files.readString(file));

        runGit(checkout, git, "checkout", "--detach", base);
        CodeProposalWorkspace.applyAtCommit(
                git, checkout, base, "Example.java", "class Example {}\n", "class Example { int n; }");
        assertEquals("class Example { int n; }", Files.readString(file));
        assertEquals(base, runGit(checkout, git, "rev-parse", "HEAD"));
    }

    static String runGit(Path checkout, String git, String... args) throws Exception {
        var command = new java.util.ArrayList<>(java.util.List.of(git,
                "-c", "user.name=AgentControl Test", "-c", "user.email=test@agentcontrol.invalid",
                "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false"));
        command.addAll(java.util.List.of(args));
        var process = new ProcessBuilder(command).directory(checkout.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(5, TimeUnit.SECONDS));
            String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
            return output.strip();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    @Test
    void appliesExactReplacementAndRejectsStaleSource(@TempDir Path checkout) throws IOException {
        Path file = Files.createDirectory(checkout.resolve("src")).resolve("Example.java");
        Files.writeString(file, "class Example {}\r\n");
        assertThrows(IOException.class, () -> CodeProposalWorkspace.apply(
                checkout, "src/Example.java", "class Example {}\n", "wrong"));
        assertEquals("class Example {}\r\n", Files.readString(file));

        CodeProposalWorkspace.apply(checkout, "src/Example.java", "class Example {}\r\n", "class Example { int n; }");
        assertEquals("class Example { int n; }", Files.readString(file));
    }

    @Test
    void rejectsPathsOutsideCheckout(@TempDir Path checkout) {
        assertThrows(IllegalArgumentException.class, () -> CodeProposalWorkspace.apply(
                checkout, "../Example.java", "", "new"));
    }
}
