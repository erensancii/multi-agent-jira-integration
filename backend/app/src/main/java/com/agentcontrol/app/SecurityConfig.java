package com.agentcontrol.app;

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import com.agentcontrol.core.organization.LocalAccountRepository;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;

@Configuration
@ConditionalOnWebApplication
class SecurityConfig {
    private static final String METRICS_USERNAME = "AgentControlMetrics";

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService users(@Value("${AGENTCONTROL_PASSWORD}") String password,
                            @Value("${agentcontrol.metrics.password:}") String metricsPassword,
                            LocalAccountRepository localAccounts, PasswordEncoder encoder) {
        if (!LocalCredentials.validPassword(password)) {
            throw new IllegalArgumentException("Set AGENTCONTROL_PASSWORD to 12 or more characters and at most 72 UTF-8 bytes");
        }
        String operatorHash = encoder.encode(password);
        if (!metricsPassword.isEmpty()
                && (!LocalCredentials.validPassword(metricsPassword) || metricsPassword.equals(password))) {
            throw new IllegalArgumentException("Configure a distinct metrics password within the local password limits");
        }
        String metricsHash = metricsPassword.isEmpty() ? null : encoder.encode(metricsPassword);
        return username -> {
            if (METRICS_USERNAME.equals(username) && metricsHash != null) {
                return User.withUsername(username).password(metricsHash).roles("METRICS").build();
            }
            if ("operator".equals(username)) {
                return User.withUsername(username).password(operatorHash).roles("OPERATOR").build();
            }
            return localAccounts.passwordHash(username)
                    .map(hash -> User.withUsername(username).password(hash).roles("USER").build())
                    .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
        };
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectProvider<OidcSettings> oidcSettings,
                                 ObjectProvider<JwtDecoder> decoder) throws Exception {
        // Operator writes require a custom header. Jira deliveries authenticate with a payload signature.
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/webhooks/jira").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").hasAnyRole("OPERATOR", "METRICS")
                        .requestMatchers("/actuator/**").hasRole("OPERATOR")
                        .anyRequest().access(new WebExpressionAuthorizationManager(
                                "isAuthenticated() and !hasRole('METRICS')")))
                .httpBasic(Customizer.withDefaults());
        OidcSettings oidc = oidcSettings.getIfAvailable();
        if (oidc != null) {
            http.oauth2ResourceServer(server -> server.jwt(jwt -> jwt.decoder(decoder.getObject())
                    .jwtAuthenticationConverter(token -> new JwtAuthenticationToken(token, List.of(),
                            oidc.identity(token.getSubject())))));
        }
        return http.build();
    }
}
