package com.agentcontrol.app.organization.web;


import com.agentcontrol.app.organization.application.OrganizationConfigurations;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class OrganizationConfigurationApi {
    private final OrganizationConfigurations configurations;

    OrganizationConfigurationApi(OrganizationConfigurations configurations) {
        this.configurations = configurations;
    }

    @GetMapping("/{organizationId}/{kind:agents|repositories|policies}")
    List<Map<String, Object>> configurations(Principal actor, @PathVariable UUID organizationId,
                                             @PathVariable String kind) {
        return configurations.configurations(actor.getName(), organizationId, kind);
    }

    @GetMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    Map<String, Object> configuration(Principal actor, @PathVariable UUID organizationId,
                                      @PathVariable String kind, @PathVariable UUID id) {
        return configurations.configuration(actor.getName(), organizationId, kind, id);
    }

    @PostMapping("/{organizationId}/{kind:agents|repositories|policies}")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> createConfiguration(Principal actor, @PathVariable UUID organizationId,
                                            @PathVariable String kind, @Valid @RequestBody ConfigurationInput input) {
        return configurations.createConfiguration(actor.getName(), organizationId, kind, input.change());
    }

    @PutMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    Map<String, Object> updateConfiguration(Principal actor, @PathVariable UUID organizationId,
                                            @PathVariable String kind, @PathVariable UUID id,
                                            @Valid @RequestBody ConfigurationInput input) {
        return configurations.updateConfiguration(actor.getName(), organizationId, kind, id, input.change());
    }

    @DeleteMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteConfiguration(Principal actor, @PathVariable UUID organizationId,
                             @PathVariable String kind, @PathVariable UUID id) {
        configurations.deleteConfiguration(actor.getName(), organizationId, kind, id);
    }

    @GetMapping("/{organizationId}/policies/{policyId}/revisions")
    List<Map<String, Object>> policyRevisions(Principal actor, @PathVariable UUID organizationId,
                                             @PathVariable UUID policyId) {
        return configurations.policyRevisions(actor.getName(), organizationId, policyId);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail duplicateConfiguration(DataIntegrityViolationException failure) {
        if (!(failure.getMostSpecificCause() instanceof SQLException sql) || !"23505".equals(sql.getSQLState())) {
            throw failure;
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "That configuration name already exists.");
    }

    enum AgentRole { DEVELOPER, QA, CODE_REVIEW, SECURITY }

    record ConfigurationInput(@NotBlank @Size(max = 120) String name,
                              @NotBlank @Size(max = 500) String value,
                              @Min(0) @Max(1000) Integer maxActiveTasks, Boolean active, AgentRole agentRole) {
        OrganizationConfigurations.Change change() {
            return new OrganizationConfigurations.Change(name, value, maxActiveTasks, active,
                    agentRole == null ? null : agentRole.name());
        }
    }
}
