package com.agentcontrol.app;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

final class GitHubTextBlob {
    private static final int MAX_BYTES = 64 * 1024;

    private GitHubTextBlob() {}

    static String read(JsonNode blob, String expectedSha) throws IOException {
        int size = blob.path("size").asInt(-1);
        if (size < 0 || size > MAX_BYTES || !expectedSha.equals(blob.path("sha").asText())
                || !"base64".equals(blob.path("encoding").asText()) || !blob.path("content").isTextual()) {
            throw new IOException("Invalid or oversized GitHub blob");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(blob.path("content").asText().replaceAll("\\s+", ""));
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid GitHub blob encoding");
        }
        if (bytes.length != size || !expectedSha.equals(gitHash(bytes))) {
            throw new IOException("GitHub blob checksum did not match");
        }
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (text.indexOf(0) >= 0) throw new IOException("Expected a plain UTF-8 file");
        return text;
    }

    static String gitHash(byte[] bytes) {
        try {
            var hash = MessageDigest.getInstance("SHA-1");
            hash.update(("blob " + bytes.length + "\0").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hash.digest(bytes));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Git blob verification unavailable", failure);
        }
    }
}
