package com.agentcontrol.app.organization.application;

import com.agentcontrol.core.organization.OrganizationRole;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import com.agentcontrol.core.organization.MembershipRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrganizationAccess {
    private final MembershipRepository memberships;

    public OrganizationAccess(MembershipRepository memberships) {
        this.memberships = memberships;
    }

    public void require(String username, UUID organizationId, OrganizationRole.Permission permission) {
        var role = memberships.findRole(organizationId, username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        if (!role.permits(permission)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This organization role cannot perform the action");
        }
    }
}
