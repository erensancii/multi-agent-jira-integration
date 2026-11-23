package com.agentcontrol.core.organization;

import java.util.List;
import java.util.UUID;

public interface OrganizationRepository {
    void create(Organization organization, String username, OrganizationRole role);
    List<Membership> findMemberships(String username);
    List<Member> findMembers(UUID organizationId);
    void lockMembershipChanges(UUID organizationId);
    void addMember(UUID organizationId, String username, OrganizationRole role);
    boolean grantMember(UUID organizationId, String username, OrganizationRole role);
    boolean changeMemberRole(UUID organizationId, String username, OrganizationRole role);
    boolean removeMember(UUID organizationId, String username);

    record Membership(UUID id, String name, OrganizationRole role) {}
    record Member(String username, OrganizationRole role) {}
}
