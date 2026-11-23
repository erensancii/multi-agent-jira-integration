package com.agentcontrol.app.organization.api;

import com.agentcontrol.core.organization.OrganizationRole;
import com.agentcontrol.app.organization.application.OrganizationDirectory;
import com.agentcontrol.core.organization.OrganizationRepository.Membership;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class OrganizationDirectoryApi {
    private final OrganizationDirectory directory;

    OrganizationDirectoryApi(OrganizationDirectory directory) {
        this.directory = directory;
    }

    @GetMapping
    List<OrganizationResponse> list(Principal actor) {
        return directory.list(actor.getName()).stream().map(OrganizationResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    OrganizationResponse create(Principal actor, @Valid @RequestBody OrganizationInput input) {
        return OrganizationResponse.from(directory.create(actor.getName(), input.name()));
    }

    record OrganizationInput(@NotBlank @Size(max = 120) String name) {}

    record OrganizationResponse(UUID id, String name, String role, Set<OrganizationRole.Permission> permissions) {
        static OrganizationResponse from(Membership membership) {
            return new OrganizationResponse(membership.id(), membership.name(), membership.role().name(),
                    membership.role().permissions());
        }
    }
}
