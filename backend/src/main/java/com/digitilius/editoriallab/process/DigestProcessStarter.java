// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeProcess;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Starts the digest-cycle process for a manual or scheduled trigger (reusable from REST in 9.6).
 */
@Component
public class DigestProcessStarter {

    private static final Logger log = LoggerFactory.getLogger(DigestProcessStarter.class);

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final ProcessDeployer processDeployer;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final TransactionTemplate requiresNew;

    public DigestProcessStarter(EngineClient engineClient,
                                EngineProperties properties,
                                ProcessDeployer processDeployer,
                                DataManager dataManager,
                                SystemAuthenticator systemAuthenticator,
                                PlatformTransactionManager transactionManager) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.processDeployer = processDeployer;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public DigestLaunchOutcome startManual(UUID officeId, String processKey) {
        return systemAuthenticator.withSystem(() -> {
            if (!properties.isEnabled()) {
                return new DigestLaunchOutcome.SkippedEngineDisabled();
            }
            OfficeProcess officeProcess = loadOfficeProcess(officeId, processKey);
            if (officeProcess == null) {
                throw new IllegalArgumentException("No office process for office " + officeId + " key " + processKey);
            }
            return startInternal(officeProcess, null, null);
        });
    }

    public DigestLaunchOutcome startScheduled(UUID officeProcessId, Instant slot) {
        return systemAuthenticator.withSystem(() -> {
            if (!properties.isEnabled()) {
                return new DigestLaunchOutcome.SkippedEngineDisabled();
            }
            OfficeProcess officeProcess = dataManager.load(OfficeProcess.class)
                    .id(officeProcessId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.INSTANCE_NAME))
                    .one();
            OffsetDateTime slotOffset = slot.atOffset(ZoneOffset.UTC);
            return startInternal(officeProcess, slotOffset, slotOffset);
        });
    }

    private OfficeProcess loadOfficeProcess(UUID officeId, String processKey) {
        return dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId "
                        + "and op.processKey = :key")
                .parameter("officeId", officeId)
                .parameter("key", processKey.trim())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
    }

    private DigestLaunchOutcome startInternal(OfficeProcess officeProcess,
                                              @org.springframework.lang.Nullable OffsetDateTime scheduledSlot,
                                              @org.springframework.lang.Nullable OffsetDateTime periodEnd) {
        EditorialOffice office = officeProcess.getOffice();
        UUID officeId = office.getId();
        String processKey = officeProcess.getProcessKey();

        Optional<UUID> active = findActiveDigestId(officeId, processKey);
        if (active.isPresent()) {
            return new DigestLaunchOutcome.SkippedActiveDigest(active.get());
        }

        UUID digestId;
        try {
            digestId = createDigest(office, processKey, scheduledSlot, periodEnd);
        } catch (RuntimeException e) {
            if (isDuplicateSlotViolation(e)) {
                return new DigestLaunchOutcome.SkippedDuplicateSlot();
            }
            throw e;
        }

        String tenantId = officeId.toString();
        String businessKey = digestId.toString();
        try {
            processDeployer.ensureDeployed(officeId);
            List<EngineProcessInstance> running = engineClient.findProcessInstances(tenantId, businessKey);
            String processInstanceId;
            if (!running.isEmpty()) {
                processInstanceId = running.getFirst().id();
                log.info("Digest {} already has running process {}", digestId, processInstanceId);
            } else {
                Map<String, String> variables = new LinkedHashMap<>();
                variables.put(DigestCycleProcess.VAR_DIGEST_ID, businessKey);
                variables.put(DigestCycleProcess.VAR_OFFICE_ID, tenantId);
                processInstanceId = engineClient
                        .startProcess(processKey, businessKey, tenantId, variables)
                        .id();
                log.info("Started process {} for digest {}", processInstanceId, digestId);
            }
            persistProcessInstanceId(digestId, processInstanceId);
            return new DigestLaunchOutcome.Started(digestId, processInstanceId);
        } catch (RuntimeException engineFailure) {
            log.warn("Engine start failed for digest {}: {}", digestId, engineFailure.getMessage());
            deleteDigest(digestId);
            return new DigestLaunchOutcome.FailedEngine();
        }
    }

    private Optional<UUID> findActiveDigestId(UUID officeId, String processKey) {
        return dataManager.loadValue(
                        "select d.id from editlab_Digest d where d.office.id = :officeId "
                                + "and d.processKey = :key and d.status in :statuses",
                        UUID.class)
                .parameter("officeId", officeId)
                .parameter("key", processKey)
                .parameter("statuses", List.of(DigestStatus.COLLECTING.getId(), DigestStatus.SELECTION.getId()))
                .optional();
    }

    private UUID createDigest(EditorialOffice office,
                              String processKey,
                              @org.springframework.lang.Nullable OffsetDateTime scheduledSlot,
                              @org.springframework.lang.Nullable OffsetDateTime periodEnd) {
        return requiresNew.execute(status -> {
            Digest digest = dataManager.create(Digest.class);
            digest.setOffice(office);
            digest.setProcessKey(processKey);
            digest.setStatus(DigestStatus.COLLECTING);
            digest.setScheduledSlot(scheduledSlot);
            digest.setPeriodEnd(periodEnd);
            digest = dataManager.save(digest);
            return digest.getId();
        });
    }

    private void persistProcessInstanceId(UUID digestId, String processInstanceId) {
        requiresNew.executeWithoutResult(status -> {
            Digest digest = dataManager.load(Digest.class).id(digestId).one();
            digest.setProcessInstanceId(processInstanceId);
            dataManager.save(digest);
        });
    }

    private void deleteDigest(UUID digestId) {
        requiresNew.executeWithoutResult(status -> {
            dataManager.load(Digest.class).id(digestId).optional().ifPresent(dataManager::remove);
        });
    }

    private static boolean isDuplicateSlotViolation(RuntimeException exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return "IDX_UNQ_EDITLAB_DIGEST_OFFICE_KEY_SLOT".equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }
}