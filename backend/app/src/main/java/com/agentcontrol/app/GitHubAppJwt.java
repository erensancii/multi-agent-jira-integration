package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

final class GitHubAppJwt {
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private final ObjectMapper json;
    private final String clientId;
    private final PrivateKey key;

    GitHubAppJwt(ObjectMapper json, String clientId, PrivateKey key) {
        if (clientId.isBlank()) throw new IllegalArgumentException("Set GITHUB_APP_CLIENT_ID");
        this.json = json;
        this.clientId = clientId;
        this.key = key;
    }

    static PrivateKey readKey(String pem) throws GeneralSecurityException {
        if (!pem.contains("-----BEGIN PRIVATE KEY-----") || !pem.contains("-----END PRIVATE KEY-----")) {
            throw new IllegalArgumentException("Expected an unencrypted PKCS#8 GitHub App key");
        }
        byte[] der = Base64.getDecoder().decode(pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "").replaceAll("\\s+", ""));
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } finally {
            java.util.Arrays.fill(der, (byte) 0);
        }
    }

    String sign(Instant now) throws GeneralSecurityException, IOException {
        String header = URL_ENCODER.encodeToString(json.writeValueAsBytes(Map.of("alg", "RS256", "typ", "JWT")));
        String claims = URL_ENCODER.encodeToString(json.writeValueAsBytes(Map.of(
                "iss", clientId, "iat", now.minusSeconds(60).getEpochSecond(), "exp", now.plusSeconds(300).getEpochSecond())));
        String input = header + "." + claims;
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key);
        signer.update(input.getBytes(StandardCharsets.US_ASCII));
        return input + "." + URL_ENCODER.encodeToString(signer.sign());
    }
}
