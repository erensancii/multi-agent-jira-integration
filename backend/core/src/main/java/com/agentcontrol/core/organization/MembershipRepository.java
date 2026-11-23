package com.agentcontrol.core.organization;

import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository {
    Optional<OrganizationRole> findRole(UUID organizationId, String username);
}
