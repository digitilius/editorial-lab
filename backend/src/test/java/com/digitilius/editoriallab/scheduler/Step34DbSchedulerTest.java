// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.github.kagkarlsson.scheduler.task.Task;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step34DbSchedulerTest.ProbeTasksConfiguration.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT0.2S",
            "db-scheduler.threads=1"
        })
class Step34DbSchedulerTest {

    static final String PROBE_TASK_NAME = "step34.probe";

    @Autowired
    ApplicationTaskEnqueue applicationTaskEnqueue;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    Step34ProbeTaskHandler probeHandler;

    private boolean awaitRowRemoved(String instanceId, long timeout, TimeUnit unit) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + unit.toNanos(timeout);
        while (System.nanoTime() < deadlineNanos) {
            Integer remaining =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM scheduled_tasks WHERE task_instance = ?",
                            Integer.class,
                            instanceId);
            if (remaining != null && remaining == 0) {
                return true;
            }
            Thread.sleep(50);
        }
        Integer remaining =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM scheduled_tasks WHERE task_instance = ?",
                        Integer.class,
                        instanceId);
        return remaining != null && remaining == 0;
    }

    @AfterEach
    void cleanupProbeRows() {
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_name = ?", PROBE_TASK_NAME);
        probeHandler.reset();
    }

    @Test
    void enqueuePersistsRowAndProbeTaskExecutes() throws Exception {
        String instanceId = UUID.randomUUID().toString();
        byte[] payload = "step-3.4-probe".getBytes();
        Instant executeAt = Instant.now().plusMillis(100);

        applicationTaskEnqueue.scheduleOneTime(PROBE_TASK_NAME, instanceId, payload, executeAt);

        Map<String, Object> row =
                jdbcTemplate.queryForMap(
                        "SELECT task_name, task_instance, picked, consecutive_failures FROM scheduled_tasks"
                                + " WHERE task_instance = ?",
                        instanceId);
        assertThat(row.get("task_name")).isEqualTo(PROBE_TASK_NAME);
        assertThat(row.get("task_instance")).isEqualTo(instanceId);
        assertThat(row.get("picked")).isEqualTo(false);
        Object failures = row.get("consecutive_failures");
        assertThat(failures == null || ((Number) failures).intValue() == 0).isTrue();

        assertThat(probeHandler.awaitInvocation(10, TimeUnit.SECONDS)).isTrue();
        assertThat(probeHandler.invocationCount()).isEqualTo(1);

        // One-time tasks are removed from scheduled_tasks after successful completion (db-scheduler 17.x).
        assertThat(awaitRowRemoved(instanceId, 5, TimeUnit.SECONDS)).isTrue();
    }

    @TestConfiguration
    static class ProbeTasksConfiguration {

        @Bean
        Task<byte[]> step34ProbeTask(Step34ProbeTaskHandler handler) {
            return Tasks.oneTime(PROBE_TASK_NAME, byte[].class)
                    .execute(
                            (inst, ctx) -> {
                                handler.recordInvocation(inst.getData());
                            });
        }

        @Bean
        Step34ProbeTaskHandler step34ProbeTaskHandler() {
            return new Step34ProbeTaskHandler();
        }
    }

    static final class Step34ProbeTaskHandler {

        private final AtomicInteger invocations = new AtomicInteger();
        private CountDownLatch latch = new CountDownLatch(1);

        void recordInvocation(byte[] data) {
            invocations.incrementAndGet();
            latch.countDown();
        }

        void reset() {
            invocations.set(0);
            latch = new CountDownLatch(1);
        }

        boolean awaitInvocation(long timeout, TimeUnit unit) throws InterruptedException {
            return latch.await(timeout, unit);
        }

        int invocationCount() {
            return invocations.get();
        }
    }
}