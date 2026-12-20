// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import com.digitilius.editoriallab.checks.engine.CheckRunScheduling;
import com.digitilius.editoriallab.checks.input.ChangedTextBlocks;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayload;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayloadCodec;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.scheduler.ApplicationTaskEnqueue;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.core.TimeSource;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service("editlab_CheckRunService")
public class CheckRunService {

    private static final Logger log = LoggerFactory.getLogger(CheckRunService.class);

    private final DataManager dataManager;
    private final CheckBlockRegistry checkBlockRegistry;
    private final ApplicationTaskEnqueue applicationTaskEnqueue;
    private final CheckInputService checkInputService;
    private final CheckBlockJobPayloadCodec jobPayloadCodec;
    private final ObjectMapper objectMapper;
    private final TimeSource timeSource;
    private final CheckRunReportService checkRunReportService;

    public CheckRunService(
            DataManager dataManager,
            CheckBlockRegistry checkBlockRegistry,
            ApplicationTaskEnqueue applicationTaskEnqueue,
            CheckInputService checkInputService,
            CheckBlockJobPayloadCodec jobPayloadCodec,
            ObjectMapper objectMapper,
            TimeSource timeSource,
            CheckRunReportService checkRunReportService) {
        this.dataManager = dataManager;
        this.checkBlockRegistry = checkBlockRegistry;
        this.applicationTaskEnqueue = applicationTaskEnqueue;
        this.checkInputService = checkInputService;
        this.jobPayloadCodec = jobPayloadCodec;
        this.objectMapper = objectMapper;
        this.timeSource = timeSource;
        this.checkRunReportService = checkRunReportService;
    }

    @Transactional
    public List<CheckRun> enqueue(
            UUID articleId,
            Collection<CheckType> types,
            @Nullable RunScope requestedScope,
            boolean selfCheck) {
        return enqueue(articleId, types, requestedScope, selfCheck, null);
    }

    @Transactional
    public List<CheckRun> enqueue(
            UUID articleId,
            Collection<CheckType> types,
            @Nullable RunScope requestedScope,
            boolean selfCheck,
            @Nullable UUID initiatorMembershipId) {
        return enqueue(articleId, types, requestedScope, selfCheck, initiatorMembershipId, null);
    }

    @Transactional
    public List<CheckRun> enqueue(
            UUID articleId,
            Collection<CheckType> types,
            @Nullable RunScope requestedScope,
            boolean selfCheck,
            @Nullable UUID initiatorMembershipId,
            @Nullable Integer wave) {
        if (types == null || types.isEmpty()) {
            throw new IllegalArgumentException("At least one check type is required");
        }
        LinkedHashSet<CheckType> deduped = new LinkedHashSet<>();
        for (CheckType type : types) {
            if (type == null) {
                throw new IllegalArgumentException("Check types must not contain null");
            }
            deduped.add(type);
        }

        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder
                        .addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.INSTANCE_NAME)
                        .add("currentVersion", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        TextVersion currentVersionRef = article.getCurrentVersion();
        if (currentVersionRef == null) {
            throw new ArticleHasNoCommittedVersionException(articleId);
        }
        TextVersion currentVersion =
                dataManager.load(TextVersion.class).id(currentVersionRef.getId()).one();
        if (Boolean.TRUE.equals(article.getWorkingDraftDirty())) {
            throw new DraftConflictException(DraftConflictException.Reason.DRAFT_DIRTY);
        }

        Membership initiator = resolveInitiator(article, initiatorMembershipId);

        RunScope effectiveRequest = requestedScope == null ? RunScope.CHANGED_BLOCKS : requestedScope;
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        Instant executeAt = timeSource.now().toInstant();

        SaveContext saveContext = new SaveContext();
        List<CheckRun> created = new ArrayList<>();
        List<RunEnqueuePlan> plans = new ArrayList<>();

        for (CheckType checkType : deduped) {
            ResolvedScope resolved = resolveScope(article, currentVersion, checkType, effectiveRequest);
            CheckRun run = dataManager.create(CheckRun.class);
            run.setArticle(article);
            run.setOffice(article.getOffice());
            run.setTextVersion(currentVersion);
            run.setCheckType(checkType);
            run.setScope(resolved.scope());
            run.setBlockIds(resolved.blockIdsJson());
            run.setInitiator(initiator);
            run.setSelfCheck(selfCheck);
            run.setWave(wave);

            List<String> scheduledBlocks = jobsForRun(checkType, run.getScope(), resolved.changedBlockIds());
            if (!scheduledBlocks.isEmpty()) {
                run.setStatus(CheckRunStatus.QUEUED);
                run.setReport(checkRunReportService.newQueuedReport(scheduledBlocks));
            } else {
                markCompletedImmediately(run, now);
            }

            saveContext.saving(run);
            created.add(run);
            plans.add(new RunEnqueuePlan(run, checkType, resolved.changedBlockIds()));
        }

        dataManager.save(saveContext);

        List<PendingJob> pendingJobs = new ArrayList<>();
        for (RunEnqueuePlan plan : plans) {
            if (plan.run().getStatus() != CheckRunStatus.QUEUED) {
                continue;
            }
            pendingJobs.addAll(jobsForRun(plan.run(), plan.checkType(), plan.changedBlockIds(), executeAt));
        }

        scheduleAfterCommit(pendingJobs);
        return List.copyOf(created);
    }

    /**
     * Check types that already have a run for the given article version and wave. Counts runs in any status
     * except {@link CheckRunStatus#FAILED} so a retried enqueue job stays idempotent, while expired wave runs
     * (failed in 5.5) allow the wave to run again after resubmit.
     */
    @Transactional(readOnly = true)
    public Set<CheckType> existingTypesForWave(UUID articleId, UUID textVersionId, int wave) {
        List<String> typeIds = dataManager.loadValue(
                        "select distinct r.checkType from editlab_CheckRun r "
                                + "where r.article.id = :articleId "
                                + "and r.textVersion.id = :textVersionId "
                                + "and r.wave = :wave "
                                + "and r.status <> :failedStatus",
                        String.class)
                .parameter("articleId", articleId)
                .parameter("textVersionId", textVersionId)
                .parameter("wave", wave)
                .parameter("failedStatus", CheckRunStatus.FAILED.getId())
                .list();
        LinkedHashSet<CheckType> types = new LinkedHashSet<>();
        for (String typeId : typeIds) {
            CheckType type = CheckType.fromId(typeId);
            if (type != null) {
                types.add(type);
            }
        }
        return types;
    }

    private Membership resolveInitiator(Article article, @Nullable UUID initiatorMembershipId) {
        if (initiatorMembershipId == null) {
            return null;
        }
        Membership membership = dataManager.load(Membership.class)
                .id(initiatorMembershipId)
                .fetchPlan(FetchPlan.INSTANCE_NAME)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Initiator membership not found: "
                        + initiatorMembershipId));
        if (!Objects.equals(membership.getOffice().getId(), article.getOffice().getId())) {
            throw new IllegalArgumentException("Initiator membership belongs to another office");
        }
        return membership;
    }

    private ResolvedScope resolveScope(
            Article article,
            TextVersion currentVersion,
            CheckType checkType,
            RunScope effectiveRequest) {
        if (effectiveRequest == RunScope.FULL) {
            return new ResolvedScope(RunScope.FULL, null, Set.of());
        }

        List<CheckBlock> blocks = checkBlockRegistry.byCheckType(checkType);
        boolean anyBlockScoped =
                blocks.stream().anyMatch(b -> b.descriptor().scope() == BlockScope.BLOCK);
        if (!anyBlockScoped) {
            return new ResolvedScope(RunScope.FULL, null, Set.of());
        }

        Optional<UUID> baselineVersionId =
                lastSuccessfulVersionId(article.getId(), checkType, currentVersion.getNumber());
        if (baselineVersionId.isEmpty()) {
            return new ResolvedScope(RunScope.FULL, null, Set.of());
        }

        TextVersion baselineVersion =
                dataManager.load(TextVersion.class).id(baselineVersionId.get()).one();
        Set<String> changed =
                ChangedTextBlocks.between(baselineVersion, currentVersion, checkInputService);
        String blockIdsJson = toBlockIdsJson(changed);
        return new ResolvedScope(RunScope.CHANGED_BLOCKS, blockIdsJson, changed);
    }

    Optional<UUID> lastSuccessfulVersionId(UUID articleId, CheckType checkType, int currentVersionNumber) {
        return dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r "
                        + "where r.article.id = :articleId "
                        + "and r.checkType = :checkType "
                        + "and r.status = :status "
                        + "and r.textVersion.number <= :currentNumber "
                        + "order by r.textVersion.number desc, r.finishedAt desc")
                .parameter("articleId", articleId)
                .parameter("checkType", checkType.getId())
                .parameter("status", CheckRunStatus.DONE.getId())
                .parameter("currentNumber", currentVersionNumber)
                .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder.add(
                        "textVersion", FetchPlan.INSTANCE_NAME))
                .maxResults(1)
                .optional()
                .map(run -> run.getTextVersion().getId());
    }

    private List<String> jobsForRun(CheckType checkType, RunScope scope, Set<String> changedBlockIds) {
        return CheckRunScheduling.scheduledBlockDescriptorIds(
                checkType, scope, changedBlockIds, checkBlockRegistry);
    }

    private List<PendingJob> jobsForRun(
            CheckRun run,
            CheckType checkType,
            Set<String> changedBlockIds,
            Instant executeAt) {
        List<String> descriptorIds = jobsForRun(checkType, run.getScope(), changedBlockIds);
        UUID runId = Objects.requireNonNull(run.getId(), "CheckRun id");
        List<PendingJob> jobs = new ArrayList<>(descriptorIds.size());
        for (String descriptorId : descriptorIds) {
            String instanceId = runId + ":" + descriptorId;
            byte[] payload = jobPayloadCodec.encode(new CheckBlockJobPayload(runId, descriptorId));
            jobs.add(new PendingJob(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId, payload, executeAt));
        }
        return jobs;
    }

    private static void markCompletedImmediately(CheckRun run, OffsetDateTime now) {
        run.setStatus(CheckRunStatus.DONE);
        run.setStartedAt(now);
        run.setFinishedAt(now);
        run.setReport(CheckRunReportService.EMPTY_REPORT);
    }

    private String toBlockIdsJson(Set<String> blockIds) {
        try {
            return objectMapper.writeValueAsString(blockIds.stream().sorted().toList());
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize blockIds", e);
        }
    }

    private void scheduleAfterCommit(List<PendingJob> jobs) {
        if (jobs.isEmpty()) {
            return;
        }
        Runnable enqueueAll = () -> {
            for (PendingJob job : jobs) {
                try {
                    applicationTaskEnqueue.scheduleOneTime(
                            job.taskName(), job.taskInstanceId(), job.payload(), job.executeAt());
                } catch (RuntimeException e) {
                    log.error(
                            "Failed to enqueue check block job {}: {}",
                            job.taskInstanceId(),
                            e.getMessage(),
                            e);
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueueAll.run();
                }
            });
        } else {
            enqueueAll.run();
        }
    }

    private record ResolvedScope(RunScope scope, @Nullable String blockIdsJson, Set<String> changedBlockIds) {}

    private record RunEnqueuePlan(CheckRun run, CheckType checkType, Set<String> changedBlockIds) {}

    private record PendingJob(String taskName, String taskInstanceId, byte[] payload, Instant executeAt) {}
}