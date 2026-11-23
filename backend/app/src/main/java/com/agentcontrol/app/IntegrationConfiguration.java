package com.agentcontrol.app;

import com.agentcontrol.app.task.persistence.TaskExecutionWrites;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class IntegrationConfiguration {
    @Bean
    @ConditionalOnProperty(name = "agentcontrol.claude-code.enabled", havingValue = "true")
    ClaudeCodeProposal claudeCodeProposal(ObjectMapper json,
            @Value("${agentcontrol.claude-code.model}") String model,
            @Value("${agentcontrol.claude-code.api-key-file}") String keyFile) {
        return new ClaudeCodeProposal(json, model, keyFile);
    }

    @Bean
    @ConditionalOnProperty(name = "agentcontrol.openai-code.enabled", havingValue = "true")
    OpenAiCodeProposal openAiCodeProposal(ObjectMapper json,
            @Value("${agentcontrol.openai-code.model}") String model,
            @Value("${agentcontrol.openai-code.api-key-file}") String keyFile) throws IOException {
        return new OpenAiCodeProposal(json, model, keyFile);
    }

    @Bean
    @ConditionalOnProperty(name = "agentcontrol.jira.comments-enabled", havingValue = "true")
    JiraCommentClient jiraCommentClient(ObjectMapper json,
            @Value("${agentcontrol.jira.cloud-id}") UUID cloudId,
            @Value("${agentcontrol.jira.comment-access-token}") String token) {
        return new JiraCommentClient(json, cloudId, token);
    }

    @Bean
    FixtureExecution fixtureExecution(TaskExecutionWrites writes,
            @Value("${agentcontrol.worker.fixture-isolation}") FixtureExecution.IsolationMode isolation) {
        return new FixtureExecution(writes, isolation);
    }
}
