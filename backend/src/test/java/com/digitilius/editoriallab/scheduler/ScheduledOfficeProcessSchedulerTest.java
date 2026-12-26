// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.github.kagkarlsson.scheduler.task.Task;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ScheduledOfficeProcessSchedulerTest {

    @Autowired
    List<Task<?>> schedulerTasks;

    @Test
    void recurringScheduledTickTaskBeanIsRegistered() {
        Optional<Task<?>> task = schedulerTasks.stream()
                .filter(candidate -> ScheduledOfficeProcessSchedulerConfiguration.TASK_NAME.equals(candidate.getName()))
                .findFirst();
        assertThat(task).isPresent();
        assertThat(Void.class).isEqualTo(task.orElseThrow().getDataClass());
    }
}