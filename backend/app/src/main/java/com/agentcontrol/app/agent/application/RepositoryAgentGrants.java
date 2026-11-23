package com.agentcontrol.app.agent.application;

import com.agentcontrol.app.agent.persistence.RepositoryAgentGrantStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RepositoryAgentGrants {
    private final RepositoryAgentGrantStore store;

    RepositoryAgentGrants(RepositoryAgentGrantStore store) {
        this.store = store;
    }

    public List<Map<String, Object>> grants(UUID organizationId) {
        return store.grants(organizationId);
    }

    public void grant(UUID organizationId, UUID repositoryId, UUID agentId) {
        if (!store.grant(organizationId, repositoryId, agentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository or mock agent not found");
        }
    }

    public void updateGrant(UUID organizationId, UUID repositoryId, UUID agentId, boolean readSource, boolean runFixture) {
        if (!store.update(organizationId, repositoryId, agentId, readSource, runFixture)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository agent grant not found");
        }
    }

    public void revoke(UUID organizationId, UUID repositoryId, UUID agentId) {
        store.revoke(organizationId, repositoryId, agentId);
    }
}