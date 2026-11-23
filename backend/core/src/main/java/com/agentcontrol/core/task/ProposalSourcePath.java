package com.agentcontrol.core.task;

import java.util.Locale;
import java.util.regex.Pattern;

public final class ProposalSourcePath {
    private static final Pattern PATH = Pattern.compile(
            "[A-Za-z0-9_-][A-Za-z0-9_.-]*(/[A-Za-z0-9_-][A-Za-z0-9_.-]*){0,11}");
    private static final Pattern WINDOWS_DEVICE = Pattern.compile(
            "(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])([.].*)?");

    private ProposalSourcePath() {}

    public static boolean isValid(String path) {
        if (path == null || path.length() > 240 || !PATH.matcher(path).matches()) return false;
        for (String segment : path.split("/")) {
            if (segment.endsWith(".") || WINDOWS_DEVICE.matcher(segment.toUpperCase(Locale.ROOT)).matches()) {
                return false;
            }
        }
        return true;
    }
}
