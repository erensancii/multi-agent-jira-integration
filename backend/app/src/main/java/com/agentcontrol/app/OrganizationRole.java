package com.agentcontrol.app;

import java.util.Set;
import static com.agentcontrol.app.OrganizationRole.Permission.*;

enum OrganizationRole {
    ORGANIZATION_ADMIN(Set.of(Permission.values())),
    ENGINEERING_MANAGER(Set.of(READ, SOURCE_READ, DISPATCH, PROPOSE, REVIEW, PUBLISH, WRITEBACK)),
    DEVELOPER(Set.of(READ, SOURCE_READ, PROPOSE)),
    SECURITY_REVIEWER(Set.of(READ, SOURCE_READ, REVIEW, AUDIT)),
    VIEWER(Set.of(READ));

    private final Set<Permission> permissions;

    OrganizationRole(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    Set<Permission> permissions() {
        return permissions;
    }

    boolean permits(Permission permission) {
        return permissions.contains(permission);
    }

    enum Permission { READ, ADMINISTER, DISPATCH, SOURCE_READ, PROPOSE, REVIEW, PUBLISH, WRITEBACK, AUDIT }
}
