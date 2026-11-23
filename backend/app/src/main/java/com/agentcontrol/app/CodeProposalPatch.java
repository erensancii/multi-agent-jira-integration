package com.agentcontrol.app;

import com.agentcontrol.core.task.ProposalSourcePath;
import java.util.ArrayList;
import java.util.List;

final class CodeProposalPatch {
    private static final int CONTEXT_LINES = 3;

    private CodeProposalPatch() {}

    static String create(String path, String source, String replacement) {
        if (!ProposalSourcePath.isValid(path)) throw new IllegalArgumentException("Invalid Git path");
        if (source.equals(replacement)) return "";
        var before = lines(source);
        var after = lines(replacement);
        int shared = Math.min(before.size(), after.size());
        int prefix = 0;
        while (prefix < shared && before.get(prefix).equals(after.get(prefix))) prefix++;
        int suffix = 0;
        while (suffix < shared - prefix &&
                before.get(before.size() - suffix - 1).equals(after.get(after.size() - suffix - 1))) suffix++;
        int start = Math.max(0, prefix - CONTEXT_LINES);
        int trailing = Math.min(suffix, CONTEXT_LINES);
        int beforeEnd = before.size() - suffix;
        int afterEnd = after.size() - suffix;
        var patch = new StringBuilder()
                .append("diff --git a/").append(path).append(" b/").append(path).append('\n')
                .append("--- a/").append(path).append('\n')
                .append("+++ b/").append(path).append('\n')
                .append("@@ -").append(range(start, beforeEnd + trailing))
                .append(" +").append(range(start, afterEnd + trailing)).append(" @@\n");
        append(patch, ' ', before.subList(start, prefix));
        append(patch, '-', before.subList(prefix, beforeEnd));
        append(patch, '+', after.subList(prefix, afterEnd));
        append(patch, ' ', before.subList(beforeEnd, beforeEnd + trailing));
        return patch.toString();
    }

    private static String range(int start, int end) {
        int count = end - start;
        return (count == 0 ? start : start + 1) + "," + count;
    }

    private static List<Line> lines(String text) {
        var lines = new ArrayList<Line>();
        int offset = 0;
        while (offset < text.length()) {
            int newline = text.indexOf('\n', offset);
            if (newline < 0) {
                lines.add(new Line(text.substring(offset), false));
                break;
            }
            lines.add(new Line(text.substring(offset, newline), true));
            offset = newline + 1;
        }
        return lines;
    }

    private static void append(StringBuilder patch, char prefix, List<Line> lines) {
        for (Line line : lines) {
            patch.append(prefix).append(line.text()).append('\n');
            if (!line.terminated()) patch.append("\\ No newline at end of file\n");
        }
    }

    private record Line(String text, boolean terminated) {}
}
