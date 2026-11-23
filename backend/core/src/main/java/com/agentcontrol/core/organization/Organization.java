package com.agentcontrol.core.organization;

import java.util.UUID;

public record Organization(UUID id, String name) {
    public Organization {
        java.util.Objects.requireNonNull(id);
        name = name.strip();
        if (name.isEmpty() || name.length() > 120) throw new IllegalArgumentException("Invalid organization name");
    }
}
