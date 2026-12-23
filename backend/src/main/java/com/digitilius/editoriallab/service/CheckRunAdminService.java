// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayload;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayloadCodec;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.scheduler.ApplicationTaskEnqueue;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;

@Service("editlab_CheckRunAdminService")
public class CheckRunAdminService {

    private static final int QUEUE_LIST_LIMIT = 1000;

    private static final String LIST_QUEUE_SQL =
            """
            SELECT task_name, task_instance, execution_time, picked, picked_by,
                   consecutive_failures, last_failure, last_heartbeat
            FROM scheduled_tasks
            ORDER BY execution_time DESC
            LIMIT ?
            """;

    private static final String QUEUE_JOB_EXISTS_SQL =
            "SELECT COUNT(*) FROM scheduled_tasks WHERE task_name = ? AND task_instance = ?";

    private static final String RETRY_QUEUE_UPDATE_SQL =
            """
            UPDATE scheduled_tasks
            SET execution_time = ?, consecutive_failures = 0
            WHERE task_name = ? AND task_instance = ? AND picked = FALSE
              AND (consecutive_failures > 0 OR last_failure IS NOT NULL)
            """;

    private static final String QUEUE_JOB_BY_KEY_SQL =
            """
            SELECT task_name, task_instance, execution_time, picked, picked_by,
                   consecutive_failures, last_failure, last_heartbeat
            FROM scheduled_tasks
            WHERE task_name = ? AND task_instance = ?
            """;

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final TimeSource timeSource;
    private final JdbcTemplate jdbcTemplate;
    private final CheckRunReportService checkRunReportService;
    private final CheckBlockJobPayloadCodec jobPayloadCodec;
    private final ApplicationTaskEnqueue applicationTaskEnqueue;
    private final TransactionTemplate transactionTemplate;

    public CheckRunAdminService(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            TimeSource timeSource,
            JdbcTemplate jdbcTemplate,
            CheckRunReportService checkRunReportService,
            CheckBlockJobPayloadCodec jobPayloadCodec,
            ApplicationTaskEnqueue applicationTaskEnqueue,
            PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.timeSource = timeSource;
        this.jdbcTemplate = jdbcTemplate;
        this.checkRunReportService = checkRunReportService;
        this.jobPayloadCodec = jobPayloadCodec;
        this.applicationTaskEnqueue = applicationTaskEnqueue;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public List<QueueJobRow> listQueueJobs() {
        return jdbcTemplate.query(LIST_QUEUE_SQL, (rs, rowNum) -> mapQueueRow(
                        rs.getString("task_name"),
                        rs.getString("task_instance"),
                        rs.getObject("execution_time"),
                        rs.getObject("picked"),
                        rs.getString("picked_by"),
                        rs.getObject("consecutive_failures"),
                        rs.getObject("last_failure"),
                        rs.getObject("last_heartbeat")),
                QUEUE_LIST_LIMIT);
    }

    public boolean queueJobExists(String taskName, String taskInstance) {
        Integer count = jdbcTemplate.queryForObject(
                QUEUE_JOB_EXISTS_SQL, Integer.class, taskName, taskInstance);
        return count != null && count > 0;
    }

    public CheckRunAdminOperationResult retryRun(UUID runId) {
        Objects.requireNonNull(runId, "runId");
        RetryRunMutation mutation = systemAuthenticator.withSystem(() -> transactionTemplate.execute(status -> {
            CheckRun run = dataManager.load(CheckRun.class).id(runId).optional().orElse(null);
            if (run == null) {
                return RetryRunMutation.refused(CheckRunAdminOperationResult.RUN_NOT_FOUND);
            }
            if (run.getStatus() != CheckRunStatus.FAILED) {
                return RetryRunMutation.refused(CheckRunAdminOperationResult.RUN_NOT_FAILED);
            }

            ObjectNode reportRoot = checkRunReportService.parseReport(run.getReport());
            if (!reportRoot.has("blocks") || !reportRoot.get("blocks").isObject()) {
                return RetryRunMutation.refused(CheckRunAdminOperationResult.NOTHING_TO_RETRY);
            }
            ObjectNode blocks = (ObjectNode) reportRoot.get("blocks");
            List<PendingJob> jobs = new ArrayList<>();
            List<String> blockIds = new ArrayList<>(blocks.propertyNames());
            for (String blockId : blockIds) {
                String blockStatus = checkRunReportService.blockStatus(reportRoot, blockId);
                if ("failed".equals(blockStatus)) {
                    checkRunReportService.resetBlockToPending(reportRoot, blockId);
                    jobs.add(jobForBlock(runId, blockId));
                } else if ("pending".equals(blockStatus)) {
                    String instanceId = runId + ":" + blockId;
                    if (!queueJobExists(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId)) {
                        jobs.add(jobForBlock(runId, blockId));
                    }
                }
            }
            if (jobs.isEmpty()) {
                return RetryRunMutation.refused(CheckRunAdminOperationResult.NOTHING_TO_RETRY);
            }

            run.setStatus(CheckRunStatus.QUEUED);
            run.setError(null);
            run.setFinishedAt(null);
            run.setReport(checkRunReportService.writeReport(reportRoot));
            dataManager.save(new SaveContext().saving(run));
            return RetryRunMutation.enqueued(jobs);
        }));

        if (mutation == null || mutation.result() != null) {
            return mutation != null && mutation.result() != null
                    ? mutation.result()
                    : CheckRunAdminOperationResult.RUN_NOT_FOUND;
        }
        return enqueuePendingJobs(mutation.jobs());
    }

    public CheckRunAdminOperationResult retryQueueJob(String taskName, String taskInstance) {
        Objects.requireNonNull(taskName, "taskName");
        Objects.requireNonNull(taskInstance, "taskInstance");
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        int updated = jdbcTemplate.update(
                RETRY_QUEUE_UPDATE_SQL,
                Timestamp.from(now.toInstant()),
                taskName,
                taskInstance);
        if (updated > 0) {
            return CheckRunAdminOperationResult.SUCCESS;
        }
        return classifyQueueRetryFailure(taskName, taskInstance);
    }

    private CheckRunAdminOperationResult classifyQueueRetryFailure(String taskName, String taskInstance) {
        QueueJobRow row = findQueueJob(taskName, taskInstance).orElse(null);
        if (row == null) {
            return CheckRunAdminOperationResult.QUEUE_JOB_NOT_FOUND;
        }
        if (row.picked()) {
            return CheckRunAdminOperationResult.QUEUE_JOB_PICKED;
        }
        return CheckRunAdminOperationResult.QUEUE_JOB_NOT_RETRYABLE;
    }

    private Optional<QueueJobRow> findQueueJob(String taskName, String taskInstance) {
        try {
            return Optional.of(jdbcTemplate.queryForObject(
                    QUEUE_JOB_BY_KEY_SQL,
                    (rs, rowNum) -> mapQueueRow(
                            rs.getString("task_name"),
                            rs.getString("task_instance"),
                            rs.getObject("execution_time"),
                            rs.getObject("picked"),
                            rs.getString("picked_by"),
                            rs.getObject("consecutive_failures"),
                            rs.getObject("last_failure"),
                            rs.getObject("last_heartbeat")),
                    taskName,
                    taskInstance));
        } catch (EmptyResultDataAccessException ignored) {
            return Optional.empty();
        }
    }

    private CheckRunAdminOperationResult enqueuePendingJobs(List<PendingJob> jobs) {
        for (PendingJob job : jobs) {
            if (queueJobExists(job.taskName(), job.taskInstanceId())) {
                continue;
            }
            try {
                applicationTaskEnqueue.scheduleOneTime(
                        job.taskName(), job.taskInstanceId(), job.payload(), job.executeAt());
            } catch (IllegalStateException e) {
                if (e.getMessage() != null && e.getMessage().contains("disabled")) {
                    return CheckRunAdminOperationResult.SCHEDULER_DISABLED;
                }
                throw e;
            }
        }
        return CheckRunAdminOperationResult.SUCCESS;
    }

    private PendingJob jobForBlock(UUID runId, String blockId) {
        String instanceId = runId + ":" + blockId;
        byte[] payload = jobPayloadCodec.encode(new CheckBlockJobPayload(runId, blockId));
        Instant executeAt = timeSource.now().toInstant();
        return new PendingJob(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId, payload, executeAt);
    }

    private static QueueJobRow mapQueueRow(
            String taskName,
            String taskInstance,
            Object executionTime,
            Object picked,
            @Nullable String pickedBy,
            Object consecutiveFailures,
            Object lastFailure,
            Object lastHeartbeat) {
        return new QueueJobRow(
                taskName,
                taskInstance,
                Objects.requireNonNull(toOffsetDateTime(executionTime), "execution_time"),
                asBoolean(picked),
                pickedBy,
                asInteger(consecutiveFailures),
                toOffsetDateTime(lastFailure),
                toOffsetDateTime(lastHeartbeat));
    }

    @Nullable
    private static OffsetDateTime toOffsetDateTime(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime;
        }
        if (value instanceof Instant instant) {
            return instant.atOffset(ZoneOffset.UTC);
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().atOffset(ZoneOffset.UTC);
        }
        if (value instanceof java.util.Date date) {
            return date.toInstant().atOffset(ZoneOffset.UTC);
        }
        throw new IllegalArgumentException("Unsupported timestamp type: " + value.getClass().getName());
    }

    private static boolean asBoolean(@Nullable Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return Boolean.parseBoolean(value.toString());
    }

    @Nullable
    private static Integer asInteger(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.valueOf(value.toString());
    }

    private record PendingJob(String taskName, String taskInstanceId, byte[] payload, Instant executeAt) {}

    private record RetryRunMutation(
            @Nullable CheckRunAdminOperationResult result, @Nullable List<PendingJob> jobs) {

        static RetryRunMutation refused(CheckRunAdminOperationResult result) {
            return new RetryRunMutation(result, null);
        }

        static RetryRunMutation enqueued(List<PendingJob> jobs) {
            return new RetryRunMutation(null, jobs);
        }
    }

}
