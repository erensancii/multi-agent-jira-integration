package com.agentcontrol.app.organization.application;

import com.agentcontrol.app.LocalCredentials;
import com.agentcontrol.app.OidcSettings;

import com.agentcontrol.core.organization.OrganizationRole;
import com.agentcontrol.core.organization.OrganizationRepository;
import com.agentcontrol.core.organization.MembershipRepository;
import com.agentcontrol.core.organization.LocalAccountRepository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.stereotype.Service
@ConditionalOnWebApplication
public class OrganizationMemberships {
    private final LocalAccountRepository localAccounts;
    private final PasswordEncoder encoder;
    private final OrganizationAudit audit;
    private final ObjectProvider<OidcSettings> oidc;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;

    OrganizationMemberships(LocalAccountRepository localAccounts, PasswordEncoder encoder, OrganizationAudit audit,
                           ObjectProvider<OidcSettings> oidc, OrganizationRepository organizations,
                           MembershipRepository memberships) {
        this.localAccounts = localAccounts;
        this.encoder = encoder;
        this.audit = audit;
        this.oidc = oidc;
        this.organizations = organizations;
        this.memberships = memberships;
    }

    @Transactional(readOnly = true)
    public List<OrganizationRepository.Member> list(String actor, UUID organizationId) {
        authorize(actor, organizationId);
        return organizations.findMembers(organizationId);
    }

    @Transactional
    public Map<String, String> create(String actor, UUID organizationId, String username, String password, OrganizationRole role) {
        organizations.lockMembershipChanges(organizationId);
        authorize(actor, organizationId);
        if ("operator".equals(username) || !LocalCredentials.validPassword(password)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account name or password");
        }
        if (localAccounts.register(username, encoder.encode(password)) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This username is unavailable");
        }
        organizations.addMember(organizationId, username, role);
        audit.record(organizationId, actor, "MEMBER_CREATED", username, role.name());
        return Map.of("username", username, "role", role.name());
    }

    @Transactional
    public Map<String, String> grantOidc(String actor, UUID organizationId, String subject, OrganizationRole role) {
        organizations.lockMembershipChanges(organizationId);
        authorize(actor, organizationId);
        var settings = oidc.getIfAvailable();
        if (settings == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "OIDC is disabled");
        final String identity;
        try {
            identity = settings.identity(subject);
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid OIDC subject");
        }
        if (!organizations.grantMember(organizationId, identity, role)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "OIDC identity is already a member");
        }
        audit.record(organizationId, actor, "OIDC_MEMBER_GRANTED", identity, role.name());
        return Map.of("username", identity, "role", role.name());
    }

    @Transactional
    public void changeRole(String actor, UUID organizationId, String username, OrganizationRole role) {
        organizations.lockMembershipChanges(organizationId);
        authorize(actor, organizationId);
        requireManagedMember(actor, username);
        if (!organizations.changeMemberRole(organizationId, username, role)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
        audit.record(organizationId, actor, "MEMBER_ROLE_CHANGED", username, role.name());
    }

    @Transactional
    public void remove(String actor, UUID organizationId, String username) {
        organizations.lockMembershipChanges(organizationId);
        authorize(actor, organizationId);
        requireManagedMember(actor, username);
        if (!organizations.removeMember(organizationId, username)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
        audit.record(organizationId, actor, "MEMBER_REVOKED", username, "REVOKED");
    }

    private void authorize(String username, UUID organizationId) {
        if (memberships.findRole(organizationId, username).orElse(null) != OrganizationRole.ORGANIZATION_ADMIN) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization administration unavailable");
        }
    }


    private static void requireManagedMember(String actor, String username) {
        if (actor.equals(username) || "operator".equals(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The current or bootstrap account cannot be changed");
        }
    }

}
