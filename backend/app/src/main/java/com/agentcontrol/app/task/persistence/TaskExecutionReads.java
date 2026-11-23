package com.agentcontrol.app.task.persistence;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;

@Repository
public class TaskExecutionReads {
    private final TaskExecutionJpaRepository repository;

    TaskExecutionReads(TaskExecutionJpaRepository repository) {
        this.repository = repository;
    }

    public List<Map<String, Object>> list(UUID organizationId, UUID taskId) {
        var executions = repository.recent(organizationId, taskId);
        var reviews = repository.reviews(organizationId, taskId).stream()
                .collect(Collectors.groupingBy(row -> row.get("execution_id")));
        return executions.stream().<Map<String, Object>>map(execution -> {
            var result = new LinkedHashMap<>(execution);
            result.put("review_stages", reviews.getOrDefault(execution.get("id"), List.of()));
            return result;
        }).toList();
    }
}
