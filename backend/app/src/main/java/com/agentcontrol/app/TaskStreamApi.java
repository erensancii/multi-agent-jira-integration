package com.agentcontrol.app;

import java.security.Principal;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@ConditionalOnWebApplication
class TaskStreamApi {
    private final JdbcTemplate db;
    private final TaskEventStreaming streaming;

    TaskStreamApi(JdbcTemplate db, TaskEventStreaming streaming) {
        this.db = db;
        this.streaming = streaming;
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/stream",
            headers = "X-AgentControl=1", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<StreamingResponseBody> stream(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @RequestHeader(name = "Last-Event-ID", defaultValue = "0") int cursor) {
        if (cursor < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid task event cursor");
        }
        String username = actor.getName();
        if (db.queryForList("""
                SELECT t.id FROM engineering_task t JOIN organization_member m
                    ON m.organization_id = t.organization_id AND m.username = ?
                WHERE t.organization_id = ? AND t.id = ? AND t.mode = 'JIRA'
                """, UUID.class, username, organizationId, taskId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found");
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore().noTransform())
                .header("X-Accel-Buffering", "no")
                .body(output -> streaming.stream(organizationId, taskId, username, cursor, output));
    }
}
