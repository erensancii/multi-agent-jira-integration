package com.agentcontrol.core;

import java.util.regex.Pattern;

public final class DocumentationProposal {
    private static final String HEADING = "## Project summary";
    private static final Pattern PARAGRAPH = Pattern.compile("[\\p{L}\\p{N}\\p{M} .,!?'’()–-]{30,500}");

    private static final Pattern BARE_WEB_LINK = Pattern.compile("\\bwww\\.", Pattern.CASE_INSENSITIVE);

    private DocumentationProposal() {}

    public static ExecutionArtifact appendSummary(String original, String summary) {
        String text = summary.strip();
        if (!PARAGRAPH.matcher(text).matches() || !Character.isLetterOrDigit(text.codePointAt(0))
                || BARE_WEB_LINK.matcher(text).find()) {
            throw new IllegalArgumentException("Expected a short plain-text project summary");
        }
        return ExecutionArtifact.fromDiff(prefix(original) + text + newline(original));
    }

    public static void verify(String original, ExecutionArtifact proposed) {
        String prefix = prefix(original);
        String candidate = proposed.content();
        if (!candidate.startsWith(prefix) || !candidate.endsWith(newline(original))
                || candidate.length() < prefix.length() + newline(original).length()) {
            throw new IllegalArgumentException("Proposal changed the original README");
        }
        String summary = candidate.substring(prefix.length(), candidate.length() - newline(original).length());
        if (!appendSummary(original, summary).equals(proposed)) {
            throw new IllegalArgumentException("Proposal is not a canonical summary-only change");
        }
    }

    private static String prefix(String original) {
        if (original.lines().anyMatch(HEADING::equalsIgnoreCase)) {
            throw new IllegalArgumentException("README already contains a project summary");
        }
        String newline = newline(original);
        String separator = original.endsWith(newline + newline) || original.isEmpty()
                ? "" : original.endsWith(newline) ? newline : newline + newline;
        return original + separator + HEADING + newline + newline;
    }

    private static String newline(String original) {
        return original.contains("\r\n") ? "\r\n" : "\n";
    }
}
