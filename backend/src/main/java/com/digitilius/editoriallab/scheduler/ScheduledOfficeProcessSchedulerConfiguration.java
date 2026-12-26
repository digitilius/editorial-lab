// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.digitilius.editoriallab.process.schedule.ScheduledOfficeProcessRunner;
import com.github.kagkarlsson.scheduler.task.Task;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import com.github.kagkarlsson.scheduler.task.schedule.FixedDelay;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ScheduledOfficeProcessSchedulerConfiguration {

    public static final String TASK_NAME = "office-process.scheduled-tick";

    @Bean
    Task<Void> scheduledOfficeProcessTask(
            ScheduledOfficeProcessRunner runner, ScheduledProcessProperties properties) {
        return Tasks.recurring(TASK_NAME, FixedDelay.of(properties.getTickInterval()))
                .execute((instance, executionContext) -> runner.runOnce());
    }
}