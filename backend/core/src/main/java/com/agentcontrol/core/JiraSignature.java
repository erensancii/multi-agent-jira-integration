package com.agentcontrol.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class JiraSignature {
    private static final String HEADER_PREFIX = "sha256=";
    private static final String ALGORITHM = "HmacSHA256";

    private JiraSignature() {}

    public static boolean matches(String secret, byte[] body, String header) {
        if (header == null || !header.startsWith(HEADER_PREFIX)
                || header.length() != HEADER_PREFIX.length() + 64) {
            return false;
        }

        byte[] presented;
        try {
            presented = HexFormat.of().parseHex(header, HEADER_PREFIX.length(), header.length());
        } catch (IllegalArgumentException invalidHex) {
            return false;
        }

        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return MessageDigest.isEqual(mac.doFinal(body), presented);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot verify Jira webhook signatures", failure);
        }
    }
}
