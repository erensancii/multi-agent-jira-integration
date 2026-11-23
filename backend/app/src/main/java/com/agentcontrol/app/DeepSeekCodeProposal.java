package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "agentcontrol.deepseek-code.enabled", havingValue = "true")
final class DeepSeekCodeProposal implements CodeProposalModel {
    private final OpenAiCodeProposal client;

    DeepSeekCodeProposal(ObjectMapper json, @Value("${agentcontrol.deepseek-code.model}") String model,
                         @Value("${agentcontrol.deepseek-code.api-key-file}") String keyFile) throws IOException {
        client = new OpenAiCodeProposal(json, model, keyFile, true);
    }

    public String model() {
        return client.model();
    }

    public String propose(String description, String path, String source) throws IOException, InterruptedException {
        return client.propose(description, path, source);
    }
}
