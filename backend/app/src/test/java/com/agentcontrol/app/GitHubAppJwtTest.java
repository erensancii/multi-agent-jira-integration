package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GitHubAppJwtTest {
    @Test
    void signsClaimsWithTheConfiguredAppKey() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        var json = new ObjectMapper();
        var time = Instant.parse("2026-01-01T00:00:00Z");
        var jwt = new GitHubAppJwt(json, "app-client-id", keys.getPrivate());
        var parts = jwt.sign(time).split("\\.");
        var decoder = Base64.getUrlDecoder();
        assertEquals("RS256", json.readTree(decoder.decode(parts[0])).path("alg").asText());
        var claims = json.readTree(decoder.decode(parts[1]));
        assertEquals("app-client-id", claims.path("iss").asText());
        assertEquals(time.minusSeconds(60).getEpochSecond(), claims.path("iat").asLong());
        assertEquals(time.plusSeconds(300).getEpochSecond(), claims.path("exp").asLong());
        var signature = Signature.getInstance("SHA256withRSA");
        signature.initVerify(keys.getPublic());
        signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(signature.verify(decoder.decode(parts[2])));
    }
}
