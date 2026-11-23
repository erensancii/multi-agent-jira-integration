package com.agentcontrol.app.organization.web;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.AUDIT;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.organization.application.OrganizationAudit;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class OrganizationAuditApi {
    private final OrganizationAccess access;
    private final OrganizationAudit audit;

    OrganizationAuditApi(OrganizationAccess access, OrganizationAudit audit) {
        this.access = access;
        this.audit = audit;
    }

    @GetMapping("/{organizationId}/audit")
    List<Map<String, Object>> audit(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, AUDIT);
        return audit.recent(organizationId);
    }

    @GetMapping("/{organizationId}/audit/page")
    OrganizationAudit.Page auditPage(Principal actor, @PathVariable UUID organizationId,
            @RequestParam(required = false) String eventType, @RequestParam(required = false) String eventActor,
            @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "50") int limit) {
        access.require(actor.getName(), organizationId, AUDIT);
        return audit.page(organizationId, eventType, eventActor, cursor, limit);
    }
}
