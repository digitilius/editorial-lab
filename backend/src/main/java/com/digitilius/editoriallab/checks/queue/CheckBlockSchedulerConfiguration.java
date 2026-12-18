// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import com.github.kagkarlsson.scheduler.task.Task;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CheckBlockSchedulerConfiguration {

    @Bean
    Task<byte[]> checkBlockExecuteTask(CheckBlockJobHandler handler, CheckBlockFailureHandler failureHandler) {
        return Tasks.oneTime(CheckBlockTaskNames.EXECUTE_BLOCK, byte[].class)
                .onFailure(failureHandler)
                .execute((inst, ctx) -> handler.execute(
                        inst.getData(), ctx.getExecution().consecutiveFailures));
    }
}