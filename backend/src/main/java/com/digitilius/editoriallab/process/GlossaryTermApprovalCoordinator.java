// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component("editlab_GlossaryTermApprovalCoordinator")
public class GlossaryTermApprovalCoordinator {

    private static final Logger log = LoggerFactory.getLogger(GlossaryTermApprovalCoordinator.class);

    private final GlossaryTermApprovalProcessStarter processStarter;
    private final TaskProjection taskProjection;
    private final DataManager dataManager;

    public GlossaryTermApprovalCoordinator(GlossaryTermApprovalProcessStarter processStarter,
                                           TaskProjection taskProjection,
                                           DataManager dataManager) {
        this.processStarter = processStarter;
        this.taskProjection = taskProjection;
        this.dataManager = dataManager;
    }

    public void afterEntrySaved(UUID entryId) {
        var entry = dataManager.load(com.digitilius.editoriallab.entity.DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office"))
                .optional()
                .orElse(null);
        if (entry == null || entry.getOffice() == null
                || entry.getStatus() != DictionaryEntryStatus.PENDING_REVIEW) {
            return;
        }
        if (!processStarter.hasActiveGlossaryProcess(entry.getOffice().getId())) {
            return;
        }
        scheduleAfterCommit(entryId);
    }

    private void scheduleAfterCommit(UUID entryId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    tryStart(entryId);
                }
            });
        } else {
            tryStart(entryId);
        }
    }

    private void tryStart(UUID entryId) {
        try {
            processStarter.startIfNeeded(entryId).ifPresent(processInstanceId ->
                    taskProjection.reconcileProcessInstance(processInstanceId));
        } catch (EngineException e) {
            log.warn("glossaryTermApproval not started for entry {}: {}", entryId, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("glossaryTermApproval not started for entry {}", entryId, e);
        }
    }
}