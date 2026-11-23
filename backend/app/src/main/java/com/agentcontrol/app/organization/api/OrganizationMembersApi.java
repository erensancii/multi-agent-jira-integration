package com.agentcontrol.app.organization.api;

import com.agentcontrol.app.organization.application.OrganizationMemberships;
import com.agentcontrol.core.organization.OrganizationRole;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnWebApplication
@RequestMapping(value = "/api/organizations/{organizationId}/members", headers = "X-AgentControl=1")
class OrganizationMembersApi {
    private final OrganizationMemberships memberships;

    OrganizationMembersApi(OrganizationMemberships memberships) {
        this.memberships = memberships;
    }

    @GetMapping
    List<MemberResponse> list(Principal actor, @PathVariable UUID organizationId) {
        String username = actor.getName();
        return memberships.list(username, organizationId).stream()
                .map(member -> new MemberResponse(member.username(), member.role(), member.username().equals(username)))
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> create(Principal actor, @PathVariable UUID organizationId, @Valid @RequestBody NewMember input) {
        return memberships.create(actor.getName(), organizationId, input.username(), input.password(), input.role());
    }

    @PostMapping("/oidc")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> grantOidc(Principal actor, @PathVariable UUID organizationId, @Valid @RequestBody OidcMember input) {
        return memberships.grantOidc(actor.getName(), organizationId, input.subject(), input.role());
    }

    @PatchMapping("/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeRole(Principal actor, @PathVariable UUID organizationId, @PathVariable String username,
                    @Valid @RequestBody RoleChange input) {
        memberships.changeRole(actor.getName(), organizationId, username, input.role());
    }

    @DeleteMapping("/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(Principal actor, @PathVariable UUID organizationId, @PathVariable String username) {
        memberships.remove(actor.getName(), organizationId, username);
    }

    record MemberResponse(String username, OrganizationRole role, @JsonProperty("current_account") boolean currentAccount) {}
    record NewMember(@NotNull @Pattern(regexp = "[a-z0-9][a-z0-9._-]{2,63}") String username,
                     @NotNull String password, @NotNull OrganizationRole role) {}
    record OidcMember(@NotNull String subject, @NotNull OrganizationRole role) {}
    record RoleChange(@NotNull OrganizationRole role) {}
}
