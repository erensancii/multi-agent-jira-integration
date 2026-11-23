package com.agentcontrol.app;

import com.agentcontrol.core.task.AutomaticProposalRecovery;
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
        for (String status : List.of("QUEUED", "RUNNING", "COMPLETED", "FAILED", "CANCELLED")) {
            Gauge.builder("agentcontrol.jira.proposal.jobs", db, jdbc -> jdbc.queryForObject("""
                    SELECT count(*) FROM jira_code_proposal_job WHERE status = ?
                    """, Long.class, status))
                    .description("Persisted automatic Jira code proposal jobs by state")
                    .tag("state", status.toLowerCase(Locale.ROOT))
                    .register(registry);
        }
        Gauge.builder("agentcontrol.jira.proposal.expired", db, jdbc -> jdbc.queryForObject("""
                SELECT count(*) FROM jira_code_proposal_job
                WHERE status = 'RUNNING' AND started_at < statement_timestamp() - make_interval(secs => ?)
                """, Long.class, AutomaticProposalRecovery.MAX_RUNNING_TIME.toSeconds()))
                .description("Automatic Jira code proposal jobs awaiting interruption recovery")
                .register(registry);
        Gauge.builder("agentcontrol.jira.proposal.interrupted", db, jdbc -> jdbc.queryForObject("""
                SELECT count(*) FROM jira_code_proposal_job WHERE failure_reason = ?
                """, Long.class, AutomaticProposalRecovery.INTERRUPTED))
                .description("Retained automatic Jira code proposal jobs failed by interruption")
                .register(registry);
        for (var provider : CodeSourceSnapshots.Provider.values()) {
            String column = CodeSourceSnapshots.requestCountColumn(provider);
            Gauge.builder("agentcontrol.jira.model.requests.reserved", db, jdbc -> jdbc.queryForObject(
                    "SELECT COALESCE(sum(" + column + "), 0) FROM jira_issue_inbox", Long.class))
                    .description("Model request slots reserved across retained Jira issues")
                    .tag("provider", provider.name().toLowerCase(Locale.ROOT))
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
