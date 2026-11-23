package com.agentcontrol.app;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = {"agentcontrol.github.enabled", "agentcontrol.github.auto-proposals-enabled"}, havingValue = "true")
class JiraCodeProposalScheduler {
    private final JiraCodeProposalQueue queue;
    private final GitHubRepositoryApi github;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(JiraCodeProposalScheduler.class);
    private final UUID organization;
    private final UUID repository;
    private final CodeSourceSnapshots.Provider provider;

    JiraCodeProposalScheduler(JiraCodeProposalQueue queue, GitHubRepositoryApi github,
                              @Value("${agentcontrol.github.organization-id}") UUID organization,
                              @Value("${agentcontrol.github.local-repository-id}") UUID repository,
                              @Value("${agentcontrol.github.auto-proposal-provider}") CodeSourceSnapshots.Provider provider) {
        this.queue = queue;
        this.github = github;
        this.organization = organization;
        this.repository = repository;
        this.provider = provider;
    }

    @Scheduled(fixedDelay = 10000)
    void enqueueReadyTasks() {
        queue.recoverSavedProposals(organization, repository);
        queue.expireInterrupted(organization, repository);
        queue.cancelIneligible(organization, repository);
        if (!github.automaticProviderAvailable(provider)) return;
        queue.enqueue(organization, repository, provider);
        queue.claim(organization, repository, provider).ifPresent(claim -> {
            try {
                github.generateQueuedProposal(organization, claim, provider);
            } catch (RuntimeException failure) {
                LOG.warn("Automatic Jira proposal failed for task {} ({})", claim.taskId(), failure.getClass().getSimpleName());
                queue.fail(organization, claim, JiraCodeProposalQueue.Failure.from(failure));
            }
        });
    }
}
