package com.agentcontrol.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExecutionArtifactTest {
    @Test
    void hashesTheExactUtf8Content() {
        var artifact = ExecutionArtifact.fromDiff("Hello World!");
        assertEquals("Hello World!", artifact.content());
        assertEquals("7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069", artifact.sha256());
    }

    @Test
    void rejectsAHashThatBelongsToDifferentContent() {
        var artifact = ExecutionArtifact.fromDiff("+first");
        assertThrows(IllegalArgumentException.class, () -> new ExecutionArtifact("+second", artifact.sha256()));
    }
}
