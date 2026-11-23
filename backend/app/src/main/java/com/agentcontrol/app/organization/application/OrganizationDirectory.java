package com.agentcontrol.app.organization.application;

import com.agentcontrol.core.organization.OrganizationRole;
import com.agentcontrol.core.organization.Organization;
import com.agentcontrol.core.organization.OrganizationRepository;
import com.agentcontrol.core.organization.OrganizationRepository.Membership;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationDirectory {
    private final OrganizationRepository repository;
    private final OrganizationAudit audit;

    OrganizationDirectory(OrganizationRepository repository, OrganizationAudit audit) {
        this.repository = repository;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Membership> list(String actor) {
        return repository.findMemberships(actor);
    }

    @Transactional
    public Membership create(String actor, String name) {
        var organization = new Organization(UUID.randomUUID(), name);
        var role = OrganizationRole.ORGANIZATION_ADMIN;
        repository.create(organization, actor, role);
        audit.record(organization.id(), actor, "ORGANIZATION_CREATED", organization.id().toString(), "CREATED");
        return new Membership(organization.id(), organization.name(), role);
    }
}
