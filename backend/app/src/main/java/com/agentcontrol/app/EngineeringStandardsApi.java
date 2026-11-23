package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAccess;

import com.agentcontrol.app.organization.application.OrganizationAudit;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.ADMINISTER;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.DISPATCH;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.READ;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations/{organizationId}", headers = "X-AgentControl=1")
class EngineeringStandardsApi {
    private final JdbcTemplate db;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;

    EngineeringStandardsApi(JdbcTemplate db, OrganizationAccess access, OrganizationAudit audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping("/engineering-standards")
    List<Map<String, Object>> current(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT DISTINCT ON (standard_id) standard_id, version, title, guidance, approved_by, approved_at,
                       repository_id, repository_name
                FROM engineering_standard_revision WHERE organization_id = ?
                ORDER BY standard_id, version DESC
                """, organizationId);
    }

    @GetMapping("/engineering-standards/{standardId}/revisions")
    List<Map<String, Object>> history(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID standardId) {
        access.require(actor.getName(), organizationId, READ);
        var versions = db.queryForList("""
                SELECT standard_id, version, title, guidance, approved_by, approved_at, repository_id, repository_name
                FROM engineering_standard_revision WHERE organization_id = ? AND standard_id = ?
                ORDER BY version DESC
                """, organizationId, standardId);
        if (versions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Engineering standard not found");
        return versions;
    }

    @PostMapping("/engineering-standards")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> create(Principal actor, @PathVariable UUID organizationId,
                               @Valid @RequestBody StandardInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        String repositoryName = input.repositoryId() == null ? null : db.queryForList("""
                SELECT name FROM organization_configuration
                WHERE organization_id = ? AND kind = 'repositories' AND id = ? FOR SHARE
                """, String.class, organizationId, input.repositoryId()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found"));
        return addRevision(organizationId, UUID.randomUUID(), 1, input, actor.getName(), input.repositoryId(), repositoryName);
    }

    @PutMapping("/engineering-standards/{standardId}")
    @Transactional
    Map<String, Object> revise(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID standardId,
                               @RequestParam @Positive int expectedVersion, @Valid @RequestBody StandardInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        db.queryForObject("SELECT id FROM organization WHERE id = ? FOR NO KEY UPDATE", UUID.class, organizationId);
        var current = db.queryForList("""
                SELECT version, repository_id, repository_name FROM engineering_standard_revision
                WHERE organization_id = ? AND standard_id = ? ORDER BY version DESC LIMIT 1
                """, organizationId, standardId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Engineering standard not found"));
        if ((int) current.get("version") != expectedVersion) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The engineering standard has a newer revision");
        }
        UUID repositoryId = (UUID) current.get("repository_id");
        if (input.repositoryId() != null && !input.repositoryId().equals(repositoryId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Engineering standard scope cannot be changed");
        }
        return addRevision(organizationId, standardId, expectedVersion + 1, input, actor.getName(),
                repositoryId, (String) current.get("repository_name"));
    }

    @GetMapping("/tasks/{taskId}/engineering-standards")
    List<Map<String, Object>> taskStandards(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        if (db.queryForList("""
                SELECT id FROM engineering_task WHERE organization_id = ? AND id = ? AND mode = 'JIRA'
                """, UUID.class, organizationId, taskId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found");
        }
        return db.queryForList("""
                SELECT r.standard_id, r.version, r.title, r.guidance, r.approved_by, r.approved_at,
                       r.repository_id, r.repository_name
                FROM task_engineering_standard s JOIN engineering_standard_revision r
                    ON (s.organization_id, s.standard_id, s.version) = (r.organization_id, r.standard_id, r.version)
                WHERE s.organization_id = ? AND s.task_id = ? ORDER BY r.title, r.standard_id
                """, organizationId, taskId);
    }

    @PutMapping("/tasks/{taskId}/engineering-standards/{standardId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void pinStandard(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                     @PathVariable UUID standardId, @RequestParam @Positive int version) {
        access.require(actor.getName(), organizationId, DISPATCH);
        var task = lockQueuedTask(organizationId, taskId);
        var revision = db.queryForList("""
                SELECT repository_id FROM engineering_standard_revision
                WHERE organization_id = ? AND standard_id = ? AND version = ?
                """, organizationId, standardId, version).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Engineering standard revision not found"));
        if (revision.get("repository_id") != null && !revision.get("repository_id").equals(task.get("repository_id"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Engineering standard applies to a different repository");
        }
        int changed = db.update("""
                INSERT INTO task_engineering_standard (organization_id, task_id, standard_id, version)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, standard_id) DO UPDATE SET version = EXCLUDED.version
                WHERE task_engineering_standard.version <> EXCLUDED.version
                """, organizationId, taskId, standardId, version);
        if (changed > 0) {
            audit.record(organizationId, actor.getName(), "TASK_STANDARD_PINNED", taskId.toString(),
                    standardId + ":" + version);
        }
    }

    @DeleteMapping("/tasks/{taskId}/engineering-standards/{standardId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void unlinkStandard(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                        @PathVariable UUID standardId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        lockQueuedTask(organizationId, taskId);
        if (db.update("""
                DELETE FROM task_engineering_standard WHERE organization_id = ? AND task_id = ? AND standard_id = ?
                """, organizationId, taskId, standardId) > 0) {
            audit.record(organizationId, actor.getName(), "TASK_STANDARD_UNLINKED", taskId.toString(), standardId.toString());
        }
    }

    private Map<String, Object> lockQueuedTask(UUID organizationId, UUID taskId) {
        var task = db.queryForList("""
                SELECT status, repository_id FROM engineering_task
                WHERE organization_id = ? AND id = ? AND mode = 'JIRA' FOR UPDATE
                """, organizationId, taskId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found"));
        if (!"QUEUED".equals(task.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only queued Jira tasks can change standards");
        }
        return task;
    }

    private Map<String, Object> addRevision(UUID organizationId, UUID standardId, int version,
                                            StandardInput input, String actor, UUID repositoryId, String repositoryName) {
        if (input.title().indexOf(0) >= 0 || input.guidance().indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Engineering standard contains invalid text");
        }
        var revision = db.queryForMap("""
                INSERT INTO engineering_standard_revision
                    (organization_id, standard_id, version, title, guidance, approved_by, repository_id, repository_name)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING standard_id, version, title, guidance, approved_by, approved_at, repository_id, repository_name
                """, organizationId, standardId, version, input.title().strip(), input.guidance().strip(), actor,
                repositoryId, repositoryName);
        audit.record(organizationId, actor, "ENGINEERING_STANDARD_APPROVED", standardId.toString(), Integer.toString(version));
        return revision;
    }

    record StandardInput(@NotBlank @Size(max = 120) String title,
                         @NotBlank @Size(max = 8000) String guidance, UUID repositoryId) {}
}
