// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import io.jmix.core.DataManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drains check-block jobs from {@code scheduled_tasks} the same way db-scheduler would
 * (via {@link CheckBlockJobHandler#execute(byte[], int)}).
 */
public final class CheckRunsTestSupport {

    private CheckRunsTestSupport() {}

    public static List<String> taskInstancesForRun(JdbcTemplate jdbcTemplate, UUID runId) {
        String prefix = runId + ":";
        return jdbcTemplate.queryForList(
                "SELECT task_instance FROM scheduled_tasks WHERE task_name = ? AND task_instance LIKE ?"
                        + " ORDER BY task_instance",
                String.class,
                CheckBlockTaskNames.EXECUTE_BLOCK,
                prefix + "%");
    }

    public static void assertQueuedJobsExist(JdbcTemplate jdbcTemplate, UUID runId, int expectedCount) {
        List<String> instances = taskInstancesForRun(jdbcTemplate, runId);
        assertThat(instances).hasSize(expectedCount);
    }

    public static void drainQueuedJobsForRun(
            JdbcTemplate jdbcTemplate, CheckBlockJobHandler jobHandler, UUID runId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT task_instance, task_data FROM scheduled_tasks WHERE task_name = ? AND task_instance LIKE ?"
                        + " ORDER BY task_instance",
                CheckBlockTaskNames.EXECUTE_BLOCK,
                runId + ":%");
        for (Map<String, Object> row : rows) {
            byte[] payload = deserializePayload(row.get("task_data"));
            jobHandler.execute(payload, 0);
            // db-scheduler removes a one-time task row after a successful execution.
            jdbcTemplate.update(
                    "DELETE FROM scheduled_tasks WHERE task_name = ? AND task_instance = ?",
                    CheckBlockTaskNames.EXECUTE_BLOCK,
                    row.get("task_instance"));
        }
    }

    public static void drainAndAssertRunDone(
            JdbcTemplate jdbcTemplate,
            CheckBlockJobHandler jobHandler,
            DataManager dataManager,
            UUID runId) {
        drainQueuedJobsForRun(jdbcTemplate, jobHandler, runId);
        CheckRun run = dataManager.load(CheckRun.class).id(runId).one();
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(taskInstancesForRun(jdbcTemplate, runId)).isEmpty();
    }

    /**
     * db-scheduler stores {@code task_data} with Java serialization by default, so the column holds a
     * serialized {@code byte[]} wrapping the JSON payload of the check block job.
     */
    static byte[] deserializePayload(Object taskData) {
        if (taskData instanceof byte[] stored && stored.length > 0 && stored[0] == '{') {
            return stored;
        }
        if (taskData instanceof byte[] stored) {
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(stored))) {
                Object value = in.readObject();
                if (value instanceof byte[] payload) {
                    return payload;
                }
                throw new IllegalStateException("Unexpected scheduled task data type: " + value.getClass());
            } catch (IOException | ClassNotFoundException e) {
                throw new IllegalStateException("Cannot read scheduled task data", e);
            }
        }
        throw new IllegalStateException("Unexpected scheduled task data: " + taskData);
    }

    public static void deleteAllCheckBlockScheduledTasks(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_name = ?", CheckBlockTaskNames.EXECUTE_BLOCK);
    }
}