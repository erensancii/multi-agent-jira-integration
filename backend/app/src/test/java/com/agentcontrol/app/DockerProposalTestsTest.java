package com.agentcontrol.app;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static com.agentcontrol.app.CodeProposalWorkspaceTest.runGit;

class DockerProposalTestsTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_PROPOSAL_DOCKER", matches = "true")
    void runsMavenAgainstTheAppliedProposalAtThePinnedCommit(@TempDir Path mirror) throws Exception {
        Path backend = Path.of("..");
        Files.copy(backend.resolve("pom.xml"), mirror.resolve("pom.xml"));
        Files.copy(backend.resolve("app/pom.xml"), Files.createDirectory(mirror.resolve("app")).resolve("pom.xml"));
        Files.copy(backend.resolve("core/pom.xml"), Files.createDirectory(mirror.resolve("core")).resolve("pom.xml"));
        String path = "core/src/main/java/Calculator.java";
        Path implementation = mirror.resolve(path);
        Files.createDirectories(implementation.getParent());
        Path test = Files.createDirectories(mirror.resolve("core/src/test/java")).resolve("CalculatorTest.java");
        String expectedTest = """
                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;
                class CalculatorTest {
                    @Test void addsTwoNumbers() { assertEquals(2, Calculator.add(1, 1)); }
                }
                """;
        String source = """
                class Calculator {
                    static int add(int left, int right) { return %s; }
                }
                """;
        var runner = new DockerProposalTests();
        String base = source.formatted("0");
        Files.writeString(implementation, base);
        Files.writeString(test, expectedTest);
        String git = System.getenv().getOrDefault("AGENTCONTROL_TEST_GIT_EXECUTABLE", "git");
        runGit(mirror, git, "init", "--object-format=sha1");
        runGit(mirror, git, "add", ".");
        runGit(mirror, git, "commit", "-m", "Maven project baseline");
        String commit = runGit(mirror, git, "rev-parse", "HEAD");
        CodeProposalWorkspace.withAppliedCheckout(git, mirror, commit, path, base, source.formatted("left + right"),
                checkout -> assertEquals(DockerProposalTests.Result.PASSED, runner.run(checkout)));
        CodeProposalWorkspace.withAppliedCheckout(git, mirror, commit, path, base, source.formatted("left + right + 1"),
                checkout -> assertEquals(DockerProposalTests.Result.FAILED, runner.run(checkout)));
        assertEquals(base, Files.readString(implementation));
        assertEquals(expectedTest, Files.readString(test));
    }
}
