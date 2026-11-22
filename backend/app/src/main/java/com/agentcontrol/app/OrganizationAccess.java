package com.agentcontrol.app;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class OrganizationAccess {
    private final JdbcTemplate db;

    OrganizationAccess(JdbcTemplate db) {
        this.db = db;
    }

    void require(String username, UUID organizationId, OrganizationRole.Permission permission) {
        String role = db.queryForList("""
                SELECT role FROM organization_member WHERE organization_id = ? AND username = ?
                """, String.class, organizationId, username).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        if (!OrganizationRole.valueOf(role).permits(permission)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This organization role cannot perform the action");
        }
    }
}
