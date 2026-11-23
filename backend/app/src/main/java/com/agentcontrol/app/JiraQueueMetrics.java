package com.agentcontrol.app;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnWebApplication
final class JiraQueueMetrics implements MeterBinder {
    private final JdbcTemplate db;

    JiraQueueMetrics(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("agentcontrol.jira.tasks", db, jdbc -> jdbc.queryForObject("""
                SELECT count(*) FROM engineering_task WHERE mode = 'JIRA' AND status = 'QUEUED'
                """, Long.class))
                .description("Jira tasks waiting for assignment or execution")
                .tag("state", "queued")
                .register(registry);
        Gauge.builder("agentcontrol.jira.tasks", db, jdbc -> jdbc.queryForObject("""
                SELECT count(*) FROM engineering_task WHERE mode = 'JIRA' AND status = 'ASSIGNED'
                """, Long.class))
                .description("Jira tasks waiting for assignment or execution")
                .tag("state", "assigned")
                .register(registry);
        for (String status : List.of("COMPLETED", "BLOCKED", "FAILED", "CANCELLED")) {
            Gauge.builder("agentcontrol.jira.task.outcomes", db, jdbc -> jdbc.queryForObject("""
                    SELECT count(*) FROM engineering_task WHERE mode = 'JIRA' AND status = ?
                    """, Long.class, status))
                    .description("Persisted Jira task attempts by terminal state")
                    .tag("state", status.toLowerCase(Locale.ROOT))
                    .register(registry);
        }
        Gauge.builder("agentcontrol.jira.claude.requests.reserved", db, jdbc -> jdbc.queryForObject("""
                SELECT COALESCE(sum(claude_request_count), 0) FROM jira_issue_inbox
                """, Long.class))
                .description("Claude request slots reserved across retained Jira issues")
                .register(registry);
        Gauge.builder("agentcontrol.jira.outbox.pending.events", db, jdbc -> jdbc.queryForObject("""
                SELECT count(*) FROM task_state_event WHERE published_at IS NULL
                """, Long.class))
                .description("Committed Jira task events awaiting broker acknowledgement")
                .register(registry);
        Gauge.builder("agentcontrol.jira.outbox.oldest", db, jdbc -> jdbc.queryForObject("""
                SELECT GREATEST(0, EXTRACT(EPOCH FROM statement_timestamp() - min(occurred_at)))
                FROM task_state_event WHERE published_at IS NULL
                """, Double.class))
                .description("Age of the oldest unpublished Jira task event")
                .baseUnit("seconds")
                .register(registry);
    }
}
