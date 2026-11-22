package com.agentcontrol.core;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraSignatureTest {
    private static final String SECRET = "It's a Secret to Everybody";
    private static final String SIGNATURE =
            "sha256=a4771c39fbe90f317c7824e83ddef3caae9cb3d976c214ace1f2937e133263c9";

    @Test
    void acceptsAtlassianReferenceVector() {
        assertTrue(JiraSignature.matches(SECRET, bytes("Hello World!"), SIGNATURE));
    }

    @Test
    void rejectsModifiedBody() {
        assertFalse(JiraSignature.matches(SECRET, bytes("Hello World! "), SIGNATURE));
    }

    @Test
    void rejectsUnsupportedAlgorithmAndInvalidHex() {
        assertFalse(JiraSignature.matches(SECRET, bytes("Hello World!"), SIGNATURE.replace("sha256=", "sha1=")));
        assertFalse(JiraSignature.matches(SECRET, bytes("Hello World!"), "sha256=" + "z".repeat(64)));
        assertFalse(JiraSignature.matches(SECRET, bytes("Hello World!"), null));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
