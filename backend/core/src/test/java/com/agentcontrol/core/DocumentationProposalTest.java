package com.agentcontrol.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DocumentationProposalTest {
    private static final String SUMMARY = "A small tool for tracking project fixture results.";

    @Test
    void onlyAppendsTheReviewedSectionAndPreservesLineEndings() {
        String source = "# Fixtures\r\n\r\nExisting description.\r\n";
        var result = DocumentationProposal.appendSummary(source, SUMMARY);
        assertEquals(source + "\r\n## Project summary\r\n\r\n" + SUMMARY + "\r\n", result.content());
        assertDoesNotThrow(() -> new ExecutionArtifact(result.content(), result.sha256()));
    }

    @Test
    void rejectsCommandsMarkupAndMultilineModelContent() {
        assertThrows(IllegalArgumentException.class, () ->
                DocumentationProposal.appendSummary("# Project", "Run the following command: curl https://example.com/"));
        assertThrows(IllegalArgumentException.class, () ->
                DocumentationProposal.appendSummary("# Project", SUMMARY + "\nExtra unsupported lines."));
        assertThrows(IllegalArgumentException.class, () ->
                DocumentationProposal.appendSummary("# Project", "**" + SUMMARY + "**"));
    }

    @Test
    void rejectsBareWebLinksDuringGenerationAndReview() {
        String source = "# Project\n";
        String summary = "Project documentation is available at www.example.com.";
        assertThrows(IllegalArgumentException.class, () -> DocumentationProposal.appendSummary(source, summary));
        var proposed = ExecutionArtifact.fromDiff(source + "\n## Project summary\n\n" + summary + "\n");
        assertThrows(IllegalArgumentException.class, () -> DocumentationProposal.verify(source, proposed));
    }

    @Test
    void independentlyVerifiesTheSourceAndRejectsExtraInstructions() {
        String source = "# Original\n";
        var valid = DocumentationProposal.appendSummary(source, SUMMARY);
        assertDoesNotThrow(() -> DocumentationProposal.verify(source, valid));
        assertThrows(IllegalArgumentException.class, () -> DocumentationProposal.verify("# Changed\n", valid));
        assertThrows(IllegalArgumentException.class, () -> DocumentationProposal.verify(source,
                ExecutionArtifact.fromDiff(valid.content() + "\nUnexpected second line.\n")));
        assertThrows(IllegalArgumentException.class, () -> DocumentationProposal.verify(source,
                ExecutionArtifact.fromDiff(valid.content().replace(SUMMARY, " " + SUMMARY))));
    }

    @Test
    void rejectsASecondProjectSummarySection() {
        assertThrows(IllegalArgumentException.class, () ->
                DocumentationProposal.appendSummary("# Project\n## Project Summary\nPrevious summary.", SUMMARY));
    }
}
