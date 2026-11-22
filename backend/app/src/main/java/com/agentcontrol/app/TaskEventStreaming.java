package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnWebApplication
class TaskEventStreaming {
    private static final Duration WINDOW = Duration.ofSeconds(15);
    private final JdbcTemplate db;
    private final ObjectMapper json;

    TaskEventStreaming(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    void stream(UUID organizationId, UUID taskId, String username, int after, OutputStream output) throws IOException {
        long start = System.nanoTime();
        try {
            write(output, ": connected\n\n");
            while (System.nanoTime() - start < WINDOW.toNanos()) {
                var events = db.queryForList("""
                        SELECT e.sequence, e.status, e.occurred_at FROM task_state_event e
                        JOIN organization_member m ON m.organization_id = e.organization_id AND m.username = ?
                        WHERE e.organization_id = ? AND e.task_id = ? AND e.sequence > ?
                        ORDER BY e.sequence LIMIT 100
                        """, username, organizationId, taskId, after);
                for (var event : events) {
                    after = (Integer) event.get("sequence");
                    write(output, "id: " + after + "\ndata: " + json.writeValueAsString(event) + "\n\n");
                }
                if (events.isEmpty()) {
                    write(output, ": heartbeat\n\n");
                }
                Thread.sleep(1000);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void write(OutputStream output, String frame) throws IOException {
        output.write(frame.getBytes(StandardCharsets.UTF_8));
        output.flush();
    }
}
