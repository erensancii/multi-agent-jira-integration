package com.agentcontrol.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record ExecutionArtifact(String content, String sha256) {
    public ExecutionArtifact {
        if (!checksum(content).equals(sha256)) {
            throw new IllegalArgumentException("Artifact hash does not match its content");
        }
    }

    public static ExecutionArtifact fromDiff(String content) {
        return new ExecutionArtifact(content, checksum(content));
    }

    private static String checksum(String content) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
