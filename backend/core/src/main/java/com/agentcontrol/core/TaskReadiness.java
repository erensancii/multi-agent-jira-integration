package com.agentcontrol.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public record TaskReadiness(Status status, Risk risk, List<String> findings) {
    private static final Pattern CRITERIA = Pattern.compile(
            "(?iu)^(?:#{1,6}\\s+)?(?:acceptance(?: criteria)?|kabul kriter(?:i|leri))\\s*(?::\\s*(.*))?$");
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?iu)\\b(payment|payments|refund|refunds|ledger|authorization|authentication|"
            + "credentials?|secrets?|ödeme|iade|iadesi|yetkilendirme|kimlik doğrulama)\\b");
    private static final Pattern LIST_MARKER = Pattern.compile("^(?:[-*•]\\s*|\\d+[.)]\\s+)(?:\\[[ xX]?]\\s*)?");

    public enum Status { READY, NEEDS_CLARIFICATION, REQUIRES_REVIEW }
    public enum Risk { SENSITIVE, UNCLASSIFIED }

    public TaskReadiness {
        findings = List.copyOf(findings);
    }

    public static TaskReadiness analyze(String summary, String description) {
        var findings = new ArrayList<String>();
        if (summary == null || summary.isBlank()) findings.add("MISSING_TITLE");
        if (description == null || description.isBlank()) {
            findings.add("MISSING_DESCRIPTION");
        } else if (criteria(description).isEmpty()) {
            findings.add("MISSING_ACCEPTANCE_CRITERIA");
        }

        boolean needsClarification = !findings.isEmpty();
        boolean sensitive = (summary != null && SENSITIVE.matcher(summary).find())
                || (description != null && SENSITIVE.matcher(description).find());
        if (sensitive) findings.add("SENSITIVE_TERMS");
        Status status = needsClarification ? Status.NEEDS_CLARIFICATION
                : sensitive ? Status.REQUIRES_REVIEW : Status.READY;
        return new TaskReadiness(status, sensitive ? Risk.SENSITIVE : Risk.UNCLASSIFIED, findings);
    }

    public static List<String> criteria(String description) {
        if (description == null || description.isBlank()) return List.of();
        var criteria = new ArrayList<String>();
        boolean inCriteria = false;
        for (String line : description.split("\\R")) {
            String text = line.strip();
            if (text.isEmpty()) continue;
            var heading = CRITERIA.matcher(text);
            if (heading.matches()) {
                inCriteria = true;
                if (heading.group(1) != null) addCriterion(criteria, heading.group(1));
                continue;
            }
            if (text.startsWith("#") || text.endsWith(":")) inCriteria = false;
            if (inCriteria) addCriterion(criteria, text);
        }
        return List.copyOf(criteria);
    }

    private static void addCriterion(List<String> criteria, String text) {
        String criterion = LIST_MARKER.matcher(text.strip()).replaceFirst("").strip();
        if (criterion.codePoints().anyMatch(Character::isLetterOrDigit)) criteria.add(criterion);
    }
}
