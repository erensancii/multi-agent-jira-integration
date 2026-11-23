package com.agentcontrol.app.task.application;

import com.agentcontrol.app.task.persistence.EngineeringTaskJpaRepository;
import com.agentcontrol.core.TaskReadiness;
import com.agentcontrol.core.task.TaskMode;
import com.agentcontrol.core.task.TaskRetryPolicy;
import com.agentcontrol.core.task.TaskStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class TaskQueries {
    private final EngineeringTaskJpaRepository repository;

    TaskQueries(EngineeringTaskJpaRepository repository) {
        this.repository = repository;
    }

    public Map<String, Object> overview(UUID organizationId) {
        return repository.overview(organizationId);
    }

    public List<Map<String, Object>> list(UUID organizationId, String search, TaskMode mode, TaskStatus status) {
        String term = search == null ? "" : search.strip();
        if (term.length() > 255 || term.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid task search");
        }
        return repository.list(organizationId, null, mode == null ? null : mode.name(),
                status == null ? null : status.name(), term, TaskRetryPolicy.MAX_ATTEMPTS)
                .stream().map(TaskQueries::withAcceptanceCriteria).toList();
    }

    public Map<String, Object> find(UUID organizationId, UUID taskId) {
        return repository.list(organizationId, taskId, null, null, "", TaskRetryPolicy.MAX_ATTEMPTS)
                .stream().findFirst().map(TaskQueries::withAcceptanceCriteria)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
    }

    private static Map<String, Object> withAcceptanceCriteria(Map<String, Object> row) {
        Map<String, Object> task = new LinkedHashMap<>(row);
        String statuses = (String) task.remove("evidence_statuses");
        if (!"JIRA".equals(task.get("mode"))) return task;
        String description = (String) task.get("issue_description");
        task.put("readiness", TaskReadiness.analyze((String) task.get("issue_summary"), description));
        var criteria = TaskReadiness.criteria(description);
        var results = new java.util.HashMap<Integer, String>();
        if (statuses != null) {
            for (String evidenceStatus : statuses.split(",")) {
                String[] fields = evidenceStatus.split(":", 2);
                results.put(Integer.parseInt(fields[0]), fields[1]);
            }
        }
        task.put("acceptance_criteria", java.util.stream.IntStream.range(0, criteria.size())
                .mapToObj(index -> Map.of("id", "AC-" + (index + 1), "text", criteria.get(index),
                        "status", results.getOrDefault(index + 1, "NOT_VERIFIED")))
                .toList());
        return task;
    }
}
