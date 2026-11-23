package com.agentcontrol.app;

import com.agentcontrol.core.ExecutionArtifact;
import java.net.URI;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
@ConditionalOnWebApplication
@ConditionalOnProperty(name = "agentcontrol.oidc.enabled", havingValue = "true")
public class OidcSettings {
    private final String issuer;
    private final String keys;
    private final String audience;
    private final String scope;

    OidcSettings(@Value("${agentcontrol.oidc.issuer}") String issuer,
                 @Value("${agentcontrol.oidc.jwk-set-uri}") String keys,
                 @Value("${agentcontrol.oidc.audience}") String audience,
                 @Value("${agentcontrol.oidc.scope}") String scope) {
        this.issuer = httpsUrl(issuer);
        this.keys = httpsUrl(keys);
        if (audience.isBlank() || scope.isBlank() || scope.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Configure an OIDC API audience and a single required scope");
        }
        this.audience = audience;
        this.scope = scope;
    }

    @Bean
    JwtDecoder jwtDecoder() {
        var decoder = NimbusJwtDecoder.withJwkSetUri(keys).build();
        decoder.setJwtValidator(validator());
        return decoder;
    }

    OAuth2TokenValidator<Jwt> validator() {
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), token -> {
            Object claim = token.getClaims().get("scope");
            boolean requiredScope = claim instanceof String scopes && Arrays.asList(scopes.split(" ")).contains(scope);
            if (token.getExpiresAt() != null && validSubject(token.getSubject()) &&
                    token.getAudience() != null && token.getAudience().contains(audience) && requiredScope) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "OIDC API claims are invalid", null));
        });
    }

    public String identity(String subject) {
        if (!validSubject(subject)) throw new IllegalArgumentException("Invalid OIDC subject");
        String key = issuer + "\0" + subject;
        return "oidc:" + ExecutionArtifact.fromDiff(key).sha256();
    }

    private static boolean validSubject(String subject) {
        return subject != null && !subject.isBlank() && subject.length() <= 255 && !subject.contains("\0");
    }

    private static String httpsUrl(String location) {
        URI uri = URI.create(location);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getRawFragment() != null || uri.getRawQuery() != null) {
            throw new IllegalArgumentException("Use HTTPS for the OIDC issuer and JWK endpoint");
        }
        return location;
    }
}
