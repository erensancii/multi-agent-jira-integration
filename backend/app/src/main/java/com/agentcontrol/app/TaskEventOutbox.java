package com.agentcontrol.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "agentcontrol.outbox.enabled", havingValue = "true")
class TaskEventOutbox {
    private static final Logger LOG = LoggerFactory.getLogger(TaskEventOutbox.class);
    private static final String TOPIC = "agent.task.state";

    private final JdbcTemplate db;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    TaskEventOutbox(JdbcTemplate db, KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.db = db;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void publishNext() throws InterruptedException, JsonProcessingException {
        var pending = db.query("""
                SELECT e.event_id, e.organization_id, e.task_id, e.sequence, e.status, e.occurred_at
                FROM task_state_event e
                WHERE e.published_at IS NULL AND e.next_publish_attempt_at <= now()
                    AND NOT EXISTS (SELECT 1 FROM task_state_event previous
                        WHERE previous.organization_id = e.organization_id AND previous.task_id = e.task_id
                            AND previous.sequence < e.sequence AND previous.published_at IS NULL)
                ORDER BY e.next_publish_attempt_at, e.organization_id, e.task_id, e.sequence
                LIMIT 1 FOR UPDATE OF e SKIP LOCKED
                """, (row, index) -> new Event(row.getObject("event_id", UUID.class),
                row.getObject("organization_id", UUID.class), row.getObject("task_id", UUID.class),
                row.getInt("sequence"), row.getString("status"), row.getObject("occurred_at", OffsetDateTime.class)))
                .stream().findFirst();
        if (pending.isEmpty()) {
            return;
        }
        Event event = pending.get();
        String payload = json.writeValueAsString(event);
        try {
            kafka.send(TOPIC, event.organizationId() + ":" + event.taskId(), payload).get(6, TimeUnit.SECONDS);
        } catch (ExecutionException | java.util.concurrent.TimeoutException | KafkaException failure) {
            db.update("""
                    UPDATE task_state_event SET next_publish_attempt_at = now() + interval '10 seconds'
                    WHERE event_id = ?
                    """, event.eventId());
            LOG.warn("Task event {} will be retried ({})", event.eventId(), failure.getClass().getSimpleName());
            return;
        }
        db.update("UPDATE task_state_event SET published_at = now() WHERE event_id = ?", event.eventId());
    }

    record Event(UUID eventId, UUID organizationId, UUID taskId, int sequence, String status, OffsetDateTime occurredAt) {
        public UUID getCorrelationId() {
            return taskId;
        }
    }
}
