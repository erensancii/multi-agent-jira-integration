package com.agentcontrol.app.organization.persistence;

import com.agentcontrol.core.organization.Organization;
import com.agentcontrol.core.organization.OrganizationRepository;
import com.agentcontrol.core.organization.OrganizationRole;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
class JpaOrganizationStore implements OrganizationRepository {
    private final OrganizationJpaRepository organizations;
    private final OrganizationMemberJpaRepository members;

    JpaOrganizationStore(OrganizationJpaRepository organizations, OrganizationMemberJpaRepository members) {
        this.organizations = organizations;
        this.members = members;
    }

    @Override
    public void create(Organization organization, String username, OrganizationRole role) {
        organizations.saveAndFlush(new OrganizationEntity(organization.id(), organization.name()));
        members.save(new OrganizationMemberEntity(organization.id(), username, role));
    }

    @Override
    public List<Membership> findMemberships(String username) {
        return organizations.memberships(username).stream()
                .map(row -> new Membership(row.getId(), row.getName(), row.getRole())).toList();
    }

    @Override
    public List<Member> findMembers(UUID organizationId) {
        return members.listMembers(organizationId);
    }

    @Override
    public void lockMembershipChanges(UUID organizationId) {
        organizations.lockMembershipChanges(organizationId);
    }

    @Override
    public void addMember(UUID organizationId, String username, OrganizationRole role) {
        members.add(organizationId, username, role.name());
    }

    @Override
    public boolean grantMember(UUID organizationId, String username, OrganizationRole role) {
        return members.grant(organizationId, username, role.name()) == 1;
    }

    @Override
    public boolean changeMemberRole(UUID organizationId, String username, OrganizationRole role) {
        return members.changeRole(organizationId, username, role) == 1;
    }

    @Override
    public boolean removeMember(UUID organizationId, String username) {
        return members.remove(organizationId, username) == 1;
    }
}

interface OrganizationJpaRepository extends JpaRepository<OrganizationEntity, UUID> {
    @Query(value = "SELECT id FROM organization WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
    java.util.Optional<UUID> lockMembershipChanges(UUID id);
    @Query("""
            select org.id as id, org.name as name, member.role as role
            from OrganizationEntity org, OrganizationMemberEntity member
            where org.id = member.organizationId and member.username = :username
            order by org.name, org.id
            """)
    List<MembershipRow> memberships(@Param("username") String username);

    interface MembershipRow {
        UUID getId();
        String getName();
        OrganizationRole getRole();
    }
}
