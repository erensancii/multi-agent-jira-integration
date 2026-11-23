package com.agentcontrol.app;

import java.nio.charset.StandardCharsets;

public final class LocalCredentials {
    private LocalCredentials() {}

    public static boolean validPassword(String password) {
        return password != null && !password.isBlank() && password.codePointCount(0, password.length()) >= 12
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
