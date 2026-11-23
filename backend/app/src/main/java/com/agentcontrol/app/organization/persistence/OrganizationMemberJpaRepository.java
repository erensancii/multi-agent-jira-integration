package com.agentcontrol.app.organization.persistence;

import com.agentcontrol.core.organization.MembershipRepository;
import com.agentcontrol.core.organization.OrganizationRole;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface OrganizationMemberJpaRepository extends JpaRepository<OrganizationMemberEntity, OrganizationMemberEntity.Key>,
        MembershipRepository {
    @Override
    @Query("""
            select member.role from OrganizationMemberEntity member
            where member.organizationId = :organizationId and member.username = :username
            """)
    Optional<OrganizationRole> findRole(@Param("organizationId") UUID organizationId, @Param("username") String username);

    @Query("""
            select new com.agentcontrol.core.organization.OrganizationRepository$Member(member.username, member.role)
            from OrganizationMemberEntity member
            where member.organizationId = :organizationId order by member.username
            """)
    List<com.agentcontrol.core.organization.OrganizationRepository.Member> listMembers(@Param("organizationId") UUID organizationId);

    @Modifying
    @Query(value = """
            INSERT INTO organization_member (organization_id, username, role) VALUES (:organizationId, :username, :role)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int grant(UUID organizationId, String username, String role);

    @Modifying
    @Query(value = """
            INSERT INTO organization_member (organization_id, username, role) VALUES (:organizationId, :username, :role)
            """, nativeQuery = true)
    void add(UUID organizationId, String username, String role);

    @Modifying
    @Query("update OrganizationMemberEntity m set m.role = :role where m.organizationId = :organizationId and m.username = :username")
    int changeRole(UUID organizationId, String username, OrganizationRole role);

    @Modifying
    @Query("delete from OrganizationMemberEntity m where m.organizationId = :organizationId and m.username = :username")
    int remove(UUID organizationId, String username);
}
