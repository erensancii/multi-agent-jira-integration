package com.agentcontrol.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JavaProposalSyntaxTest {
    @Test
    void parsesWithoutResolvingOrRunningProjectCode() throws Exception {
        var result = JavaProposalSyntax.check("""
                public class Greeting extends ProjectDependency {
                    static { throw new RuntimeException("Never executed"); }
                }
                """);
        assertEquals("PASS", result.status());
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void reportsSyntaxErrorsByLocation() throws Exception {
        var result = JavaProposalSyntax.check("class Greeting { String greeting() { return ;");
        assertEquals("FAIL", result.status());
        assertEquals(1, result.errors().getFirst().line());
    }
}
