package com.agentcontrol.app;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnWebApplication
@RequestMapping(value = "/api/organizations/{organizationId}/members", headers = "X-AgentControl=1")
class OrganizationMembersApi {
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;
    private final OrganizationAudit audit;
    private final ObjectProvider<OidcSettings> oidc;

    OrganizationMembersApi(JdbcTemplate db, PasswordEncoder encoder, OrganizationAudit audit,
                           ObjectProvider<OidcSettings> oidc) {
        this.db = db;
        this.encoder = encoder;
        this.audit = audit;
        this.oidc = oidc;
    }

    @GetMapping
    List<Map<String, Object>> list(Principal actor, @PathVariable UUID organizationId) {
        authorize(actor.getName(), organizationId);
        return db.queryForList("""
                SELECT username, role, username = ? AS current_account
                FROM organization_member WHERE organization_id = ? ORDER BY username
                """, actor.getName(), organizationId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, String> create(Principal actor, @PathVariable UUID organizationId,
                               @Valid @RequestBody NewMember input) {
        lockOrganization(organizationId);
        authorize(actor.getName(), organizationId);
        if ("operator".equals(input.username()) || !LocalCredentials.validPassword(input.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account name or password");
        }
        try {
            db.update("INSERT INTO local_account (username, password_hash) VALUES (?, ?)",
                    input.username(), encoder.encode(input.password()));
        } catch (DuplicateKeyException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This username is unavailable");
        }
        db.update("INSERT INTO organization_member (organization_id, username, role) VALUES (?, ?, ?)",
                organizationId, input.username(), input.role().name());
        audit.record(organizationId, actor.getName(), "MEMBER_CREATED", input.username(), input.role().name());
        return Map.of("username", input.username(), "role", input.role().name());
    }

    @PostMapping("/oidc")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, String> grantOidc(Principal actor, @PathVariable UUID organizationId, @Valid @RequestBody OidcMember input) {
        lockOrganization(organizationId);
        authorize(actor.getName(), organizationId);
        var settings = oidc.getIfAvailable();
        if (settings == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "OIDC is disabled");
        final String identity;
        try {
            identity = settings.identity(input.subject());
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid OIDC subject");
        }
        if (db.update("""
                INSERT INTO organization_member (organization_id, username, role) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, organizationId, identity, input.role().name()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "OIDC identity is already a member");
        }
        audit.record(organizationId, actor.getName(), "OIDC_MEMBER_GRANTED", identity, input.role().name());
        return Map.of("username", identity, "role", input.role().name());
    }

    @PatchMapping("/{username}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeRole(Principal actor, @PathVariable UUID organizationId, @PathVariable String username,
                    @Valid @RequestBody RoleChange input) {
        lockOrganization(organizationId);
        authorize(actor.getName(), organizationId);
        requireManagedMember(actor.getName(), username);
        if (db.update("UPDATE organization_member SET role = ? WHERE organization_id = ? AND username = ?",
                input.role().name(), organizationId, username) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
        audit.record(organizationId, actor.getName(), "MEMBER_ROLE_CHANGED", username, input.role().name());
    }

    @DeleteMapping("/{username}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(Principal actor, @PathVariable UUID organizationId, @PathVariable String username) {
        lockOrganization(organizationId);
        authorize(actor.getName(), organizationId);
        requireManagedMember(actor.getName(), username);
        if (db.update("DELETE FROM organization_member WHERE organization_id = ? AND username = ?",
                organizationId, username) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
        audit.record(organizationId, actor.getName(), "MEMBER_REVOKED", username, "REVOKED");
    }

    private void lockOrganization(UUID organizationId) {
        db.queryForList("SELECT id FROM organization WHERE id = ? FOR NO KEY UPDATE", UUID.class, organizationId);
    }

    private void authorize(String username, UUID organizationId) {
        if (db.queryForList("""
                SELECT username FROM organization_member WHERE organization_id = ? AND username = ?
                    AND role = 'ORGANIZATION_ADMIN'
                """, String.class, organizationId, username).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization administration unavailable");
        }
    }

    private static void requireManagedMember(String actor, String username) {
        if (actor.equals(username) || "operator".equals(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The current or bootstrap account cannot be changed");
        }
    }

    record NewMember(@NotNull @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,63}") String username,
                     @NotNull String password, @NotNull OrganizationRole role) {}
    record OidcMember(@NotNull String subject, @NotNull OrganizationRole role) {}
    record RoleChange(@NotNull OrganizationRole role) {}
}
