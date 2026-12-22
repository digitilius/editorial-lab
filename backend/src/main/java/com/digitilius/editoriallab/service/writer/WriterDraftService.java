// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.api.generated.model.JobAccepted;
import com.digitilius.editoriallab.entity.Article;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Service("editlab_WriterDraftService")
public class WriterDraftService {

    private final WriterDraftRegistry registry;
    private final WriterDraftRunner runner;

    public WriterDraftService(WriterDraftRegistry registry, WriterDraftRunner runner) {
        this.registry = registry;
        this.runner = runner;
    }

    @Transactional
    public JobAccepted startDraft(UUID initiatorUserId, UUID membershipId, Article article) {
        UUID articleId = article.getId();
        UUID jobId = UUID.randomUUID();
        ActiveWriterDraftJob active = new ActiveWriterDraftJob(jobId, initiatorUserId, membershipId);
        registry.reserve(articleId, active);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        registry.remove(articleId);
                    }
                }
            });
        }
        scheduleRunner(article, active);
        JobAccepted accepted = new JobAccepted();
        accepted.setJobId(jobId);
        accepted.setStatus(JobAccepted.StatusEnum.ACCEPTED);
        return accepted;
    }

    private void scheduleRunner(Article article, ActiveWriterDraftJob active) {
        WriterDraftRunner.DraftStart start = new WriterDraftRunner.DraftStart(
                article.getId(),
                article.getOffice().getId(),
                active.initiatorUserId(),
                active.initiatorMembershipId(),
                active.jobId());
        Runnable launch = () -> runner.startAfterCommit(start);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    launch.run();
                }
            });
        } else {
            launch.run();
        }
    }
}