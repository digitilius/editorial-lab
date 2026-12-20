// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.digitilius.editoriallab.service.LlmTraceCleanupProperties;
import com.digitilius.editoriallab.service.LlmTracePurgeService;
import com.github.kagkarlsson.scheduler.task.Task;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import com.github.kagkarlsson.scheduler.task.schedule.FixedDelay;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LlmTraceCleanupSchedulerConfiguration {

    public static final String TASK_NAME = "llm-trace.purge";

    @Bean
    Task<Void> llmTracePurgeTask(LlmTracePurgeService purgeService, LlmTraceCleanupProperties properties) {
        return Tasks.recurring(TASK_NAME, FixedDelay.of(properties.getCleanupInterval()))
                .execute((instance, executionContext) -> purgeService.runOnce());
    }
}