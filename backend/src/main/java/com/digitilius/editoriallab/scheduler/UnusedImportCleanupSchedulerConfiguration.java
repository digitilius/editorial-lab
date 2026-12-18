// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.digitilius.editoriallab.service.UnusedImportCleanupProperties;
import com.digitilius.editoriallab.service.UnusedImportCleanupService;
import com.github.kagkarlsson.scheduler.task.Task;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import com.github.kagkarlsson.scheduler.task.schedule.FixedDelay;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class UnusedImportCleanupSchedulerConfiguration {

    public static final String TASK_NAME = "imports.unused-cleanup";

    @Bean
    Task<Void> unusedImportCleanupTask(
            UnusedImportCleanupService unusedImportCleanupService, UnusedImportCleanupProperties properties) {
        return Tasks.recurring(TASK_NAME, FixedDelay.of(properties.getCleanupInterval()))
                .execute((instance, executionContext) -> unusedImportCleanupService.runOnce());
    }
}