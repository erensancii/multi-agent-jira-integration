package com.agentcontrol.app.organization.application;

import com.agentcontrol.app.organization.persistence.OrganizationAuditStore;
import com.agentcontrol.app.organization.persistence.OrganizationAuditStore.Event;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class OrganizationAudit {
    private final OrganizationAuditStore store;

    OrganizationAudit(OrganizationAuditStore store) {
        this.store = store;
    }

    public void record(UUID organizationId, String actor, String type, String target, String outcome) {
        store.record(organizationId, actor, type, target, outcome);
    }

    public List<Map<String, Object>> recent(UUID organizationId) {
        return store.recent(organizationId);
    }


    public Page page(UUID organizationId, String eventType, String actor, String cursor, int limit) {
        if (limit < 1 || limit > 100 || (eventType != null && eventType.length() > 64)
                || (actor != null && actor.length() > 120)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid audit filters or page size");
        }
        var position = cursor == null ? null : Position.decode(cursor);
        var events = store.page(organizationId, eventType, actor, position == null ? null : position.at(),
                position == null ? null : position.key(), limit + 1);
        if (events.size() <= limit) return new Page(events, null);

        var visible = events.subList(0, limit);
        var last = visible.getLast();
        return new Page(visible, new Position(last.occurredAt(), last.eventKey()).encode());
    }

    public record Page(List<Event> events, String nextCursor) {}

    private record Position(OffsetDateTime at, String key) {
        String encode() {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((at + "|" + key).getBytes(StandardCharsets.UTF_8));
        }

        static Position decode(String token) {
            if (token.length() <= 400) {
                try {
                    String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
                    int separator = decoded.indexOf('|');
                    if (separator > 0 && decoded.substring(separator + 1).matches("[A-Za-z0-9_:-]{1,240}")) {
                        return new Position(OffsetDateTime.parse(decoded.substring(0, separator)),
                                decoded.substring(separator + 1));
                    }
                } catch (IllegalArgumentException | DateTimeParseException ignored) {
                    // Report malformed Base64 and timestamps as invalid cursors.
                }
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid audit cursor");
        }
    }
}
