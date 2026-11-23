package com.agentcontrol.core;

import org.junit.jupiter.api.Test;

import static com.agentcontrol.core.TaskReadiness.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class TaskReadinessTest {
    @Test
    void extractsMultipleCriteriaAndStopsAtTheNextHeading() {
        assertEquals(java.util.List.of("Return Hello.", "Keep the old API."), TaskReadiness.criteria("""
                Fix the output.
                ## Acceptance criteria
                1. Return Hello.
                - [ ] Keep the old API.
                ## Notes
                Ignore this paragraph.
                """));
        assertEquals(java.util.List.of("Return Hello."),
                TaskReadiness.criteria("Acceptance criteria: Return Hello."));
    }

    @Test
    void detectsMissingDescriptionAndEmptyCriteriaSection() {
        assertEquals(NEEDS_CLARIFICATION, TaskReadiness.analyze("Fix greeting", null).status());
        assertEquals(NEEDS_CLARIFICATION,
                TaskReadiness.analyze("Fix greeting", "Fix the output.\nAcceptance criteria:\n- [ ]").status());
    }

    @Test
    void identifiesExplicitCriteriaAndSensitiveWork() {
        assertEquals(READY, TaskReadiness.analyze("Fix greeting",
                "Correct the output.\nAcceptance criteria:\n- Return Hello.").status());
        var result = TaskReadiness.analyze("Ödeme iadesi",
                "Sonucu değiştir.\nKabul kriterleri: Aynı talep bir kez işlenir.");
        assertEquals(REQUIRES_REVIEW, result.status());
        assertEquals(TaskReadiness.Risk.SENSITIVE, result.risk());
    }

    @Test
    void ignoresReferencesToCriteriaInRunningProse() {
        assertEquals(NEEDS_CLARIFICATION, TaskReadiness.analyze("Fix greeting",
                "See acceptance criteria: somewhere else.").status());
    }
}
