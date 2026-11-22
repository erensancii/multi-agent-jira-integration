package com.agentcontrol.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LocalCredentialsTest {
    @Test
    void acceptsOnlyNonblankPasswordsWithinBcryptLimits() {
        assertFalse(LocalCredentials.validPassword("a".repeat(11)));
        assertFalse(LocalCredentials.validPassword(" ".repeat(12)));
        assertTrue(LocalCredentials.validPassword("a".repeat(12)));
        assertTrue(LocalCredentials.validPassword("é".repeat(36)));
        assertFalse(LocalCredentials.validPassword("é".repeat(37)));
    }
}
