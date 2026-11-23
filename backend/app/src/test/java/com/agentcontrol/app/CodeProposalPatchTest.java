package com.agentcontrol.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class CodeProposalPatchTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_GIT_EXECUTABLE", matches = ".+")
    void gitAppliesThePatchAndRecreatesTheExactProposal(@TempDir Path folder) throws Exception {
        String path = "src/Example.java";
        Path source = folder.resolve(path);
        Files.createDirectories(source.getParent());
        Path patch = folder.resolve("proposal.patch");
        for (var change : List.of(
                List.of("", "class Example {}\n"),
                List.of("class Example {}\n", ""),
                List.of("class Example {\r\n}", "class Example {\r\n    int version = 2;\r\n}\r\n"))) {
            Files.writeString(source, change.getFirst());
            Files.writeString(patch, CodeProposalPatch.create(path, change.getFirst(), change.getLast()));
            var command = new ProcessBuilder(System.getenv("AGENTCONTROL_TEST_GIT_EXECUTABLE"),
                    "-c", "core.autocrlf=false", "apply",
                    "--whitespace=nowarn", patch.toString()).directory(folder.toFile()).redirectErrorStream(true);
            command.environment().put("GIT_CEILING_DIRECTORIES", folder.getParent().toString());
            var git = command.start();
            try {
                assertTrue(git.waitFor(5, TimeUnit.SECONDS), "git apply timed out");
                assertEquals(0, git.exitValue(), () -> {
                    try {
                        return new String(git.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    } catch (java.io.IOException unavailable) {
                        return "Unable to read git apply output";
                    }
                });
            } finally {
                if (git.isAlive()) git.destroyForcibly();
            }
            assertEquals(change.getLast(), Files.readString(source));
        }
    }

    @Test
    void createsAUnifiedPatchWithContextAndUnterminatedFinalLine() {
        assertEquals("""
                diff --git a/src/Example.java b/src/Example.java
                --- a/src/Example.java
                +++ b/src/Example.java
                @@ -1,2 +1,2 @@
                 class Example {
                -}
                \\ No newline at end of file
                +}
                """, CodeProposalPatch.create("src/Example.java", "class Example {\n}", "class Example {\n}\n"));
    }

    @Test
    void handlesEmptyFilesAndNoChange() {
        assertTrue(CodeProposalPatch.create("src/Example.java", "", "class Example {}\n").contains("@@ -0,0 +1,1 @@"));
        assertEquals("", CodeProposalPatch.create("src/Example.java", "same", "same"));
        assertThrows(IllegalArgumentException.class, () -> CodeProposalPatch.create("../escape", "", "new"));
    }
}
