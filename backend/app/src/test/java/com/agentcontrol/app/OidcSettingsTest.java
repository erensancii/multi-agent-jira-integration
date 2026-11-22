package com.agentcontrol.app;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.junit.jupiter.api.Assertions.*;

class OidcSettingsTest {
    private static final String ISSUER = "https://id.example.test/tenant";
    private final OidcSettings settings = settings(ISSUER);

    @Test
    void requiresTrustedIssuerDedicatedAudienceScopeAndExpiry() {
        assertFalse(settings.validator().validate(token(ISSUER, "agentcontrol", "agentcontrol.api", false)).hasErrors());
        assertTrue(settings.validator().validate(token(ISSUER, "another-api", "agentcontrol.api", false)).hasErrors());
        assertTrue(settings.validator().validate(token(ISSUER, "agentcontrol", "profile", false)).hasErrors());
        assertTrue(settings.validator().validate(token("https://other.example.test", "agentcontrol", "agentcontrol.api", false)).hasErrors());
        assertTrue(settings.validator().validate(token(ISSUER, "agentcontrol", "agentcontrol.api", true)).hasErrors());
    }

    @Test
    void isolatesTheSameSubjectAcrossIssuersAndFromLocalAccounts() {
        assertTrue(settings.identity("operator").matches("oidc:[a-f0-9]{64}"));
        assertNotEquals(settings.identity("operator"), settings("https://other.example.test").identity("operator"));
        assertNotEquals(settings.identity("operator"), settings.identity("Operator"));
        assertThrows(IllegalArgumentException.class, () -> settings.identity(" "));
    }

    private static OidcSettings settings(String issuer) {
        return new OidcSettings(issuer, issuer + "/keys", "agentcontrol", "agentcontrol.api");
    }

    private static Jwt token(String issuer, String audience, String scope, boolean expired) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("fixture").header("alg", "RS256").header("typ", "JWT")
                .claim("iss", issuer).claim("sub", "account-123").claim("aud", List.of(audience)).claim("scope", scope)
                .issuedAt(now.minusSeconds(600)).expiresAt(now.plusSeconds(expired ? -300 : 300)).build();
    }
}
