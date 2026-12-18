// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.github.kagkarlsson.scheduler.Scheduler;
import com.github.kagkarlsson.scheduler.task.Task;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class DbSchedulerTaskEnqueue implements ApplicationTaskEnqueue {

    private final ObjectProvider<Scheduler> schedulerProvider;
    private final Map<String, Task<?>> tasksByName;

    public DbSchedulerTaskEnqueue(ObjectProvider<Scheduler> schedulerProvider, List<Task<?>> tasks) {
        this.schedulerProvider = schedulerProvider;
        this.tasksByName = tasks.stream()
                .collect(Collectors.toUnmodifiableMap(
                        Task::getName,
                        Function.identity(),
                        (left, right) -> {
                            throw new IllegalStateException(
                                    "Duplicate db-scheduler task name: " + left.getName());
                        }));
    }

    @Override
    public void scheduleOneTime(
            String taskName, String taskInstanceId, byte[] payload, Instant executeAt) {
        Scheduler scheduler = schedulerProvider.getIfAvailable();
        if (scheduler == null) {
            throw new IllegalStateException(
                    "db-scheduler is disabled; set db-scheduler.enabled=true to enqueue tasks");
        }
        Task<?> task = tasksByName.get(taskName);
        if (task == null) {
            throw new IllegalArgumentException("Unknown task name: " + taskName);
        }
        if (!byte[].class.equals(task.getDataClass())) {
            throw new IllegalArgumentException(
                    "Task " + taskName + " does not use byte[] payload (data class: "
                            + task.getDataClass().getName() + ")");
        }
        scheduleBytes(task, taskInstanceId, payload, executeAt, scheduler);
    }

    @SuppressWarnings("unchecked")
    private static void scheduleBytes(
            Task<?> task, String taskInstanceId, byte[] payload, Instant executeAt, Scheduler scheduler) {
        Task<byte[]> byteTask = (Task<byte[]>) task;
        scheduler.schedule(byteTask.instance(taskInstanceId, payload), executeAt);
    }
}