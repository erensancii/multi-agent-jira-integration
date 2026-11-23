package com.agentcontrol.core.organization;

import java.util.Optional;

public interface LocalAccountRepository {
    Optional<String> passwordHash(String username);
    int register(String username, String passwordHash);
}
