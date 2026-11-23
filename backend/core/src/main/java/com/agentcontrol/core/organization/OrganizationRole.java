package com.agentcontrol.core.organization;

import java.util.Set;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.*;

public enum OrganizationRole {
    ORGANIZATION_ADMIN(Set.of(Permission.values())),
    ENGINEERING_MANAGER(Set.of(READ, SOURCE_READ, DISPATCH, PROPOSE, REVIEW, PUBLISH, WRITEBACK)),
    DEVELOPER(Set.of(READ, SOURCE_READ, PROPOSE)),
    SECURITY_REVIEWER(Set.of(READ, SOURCE_READ, REVIEW, AUDIT)),
    VIEWER(Set.of(READ));

    private final Set<Permission> permissions;

    OrganizationRole(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public boolean permits(Permission permission) {
        return permissions.contains(permission);
    }

    public enum Permission { READ, ADMINISTER, DISPATCH, SOURCE_READ, PROPOSE, REVIEW, PUBLISH, WRITEBACK, AUDIT }
}
