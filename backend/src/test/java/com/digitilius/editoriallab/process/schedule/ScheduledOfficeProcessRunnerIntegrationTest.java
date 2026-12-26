// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineException;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import com.digitilius.editoriallab.process.ProcessDeployer;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.data.PersistenceHints;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import(ScheduledOfficeProcessRunnerIntegrationTest.FixedClockConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:scheduled_office_process_runner_it;DB_CLOSE_DELAY=-1",
        "editorial.engine.enabled=true"
})
class ScheduledOfficeProcessRunnerIntegrationTest {

    @Autowired
    ScheduledOfficeProcessRunner runner;

    @Autowired
    DataManager dataManager;

    private MutableClock clock;

    @MockitoBean
    EngineClient engineClient;

    @MockitoBean
    ProcessDeployer processDeployer;

    private final List<UUID> officesToRemove = new ArrayList<>();
    private UUID officeProcessId;

    @BeforeEach
    void resetMocks() {
        reset(engineClient, processDeployer);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());
        clock = fixedClockConfiguration.clock;
        clock.setInstant(Instant.parse("2024-01-01T12:00:30Z"));
    }

    @Autowired
    FixedClockConfiguration fixedClockConfiguration;

    @AfterEach
    void cleanup() {
        var ctx = new io.jmix.core.SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
        for (UUID officeId : officesToRemove) {
            dataManager.load(Digest.class)
                    .query("select d from editlab_Digest d where d.office.id = :id")
                    .parameter("id", officeId)
                    .list()
                    .forEach(ctx::removing);
            dataManager.load(OfficeProcess.class)
                    .query("select op from editlab_OfficeProcess op where op.office.id = :id")
                    .parameter("id", officeId)
                    .list()
                    .forEach(ctx::removing);
            dataManager.load(EditorialOffice.class).id(officeId).optional().ifPresent(ctx::removing);
        }
        dataManager.save(ctx);
        officesToRemove.clear();
    }

    @Test
    void initWithoutFiring() {
        createScheduledProcess();
        runner.runOnce();
        OfficeProcess row = reloadProcess();
        assertThat(row.getLastTriggeredAt()).isNotNull();
        verify(engineClient, never()).startProcess(any(), any(), any(), any());
    }

    @Test
    void dueSlotFiresOnce() {
        createScheduledProcess();
        runner.runOnce();
        clock.setInstant(Instant.parse("2024-01-01T12:02:30Z"));
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-run", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        runner.runOnce();

        verify(engineClient, times(1)).startProcess(any(), any(), any(), any());
        assertThat(dataManager.load(Digest.class).all().list()).hasSize(1);
        OfficeProcess row = reloadProcess();
        assertThat(row.getLastTriggeredAt().toInstant()).isEqualTo(Instant.parse("2024-01-01T12:02:00Z"));
    }

    @Test
    void sameSlotDoesNotFireAgain() {
        createScheduledProcess();
        runner.runOnce();
        clock.setInstant(Instant.parse("2024-01-01T12:02:30Z"));
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-run", null, null, null, DigestCycleProcess.PROCESS_KEY, false));
        runner.runOnce();
        reset(engineClient);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());

        clock.setInstant(Instant.parse("2024-01-01T12:02:45Z"));
        runner.runOnce();

        verify(engineClient, never()).startProcess(any(), any(), any(), any());
    }

    @Test
    void misfireFiresExactlyOnce() {
        createScheduledProcess();
        runner.runOnce();
        OfficeProcess row = reloadProcess();
        row.setLastTriggeredAt(OffsetDateTime.parse("2024-01-01T11:00:00Z"));
        dataManager.save(row);

        clock.setInstant(Instant.parse("2024-01-01T14:00:30Z"));
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-misfire", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        runner.runOnce();

        verify(engineClient, times(1)).startProcess(any(), any(), any(), any());
        assertThat(reloadProcess().getLastTriggeredAt().toInstant()).isEqualTo(Instant.parse("2024-01-01T14:00:00Z"));
    }

    @Test
    void activeDigestConsumesSlotWithoutEngineCall() {
        createScheduledProcess();
        runner.runOnce();
        clock.setInstant(Instant.parse("2024-01-01T12:02:30Z"));
        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .id(officesToRemove.getFirst())
                .one();
        Digest active = dataManager.create(Digest.class);
        active.setOffice(office);
        active.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        active.setStatus(DigestStatus.COLLECTING);
        dataManager.save(active);

        runner.runOnce();

        verify(engineClient, never()).startProcess(any(), any(), any(), any());
        assertThat(reloadProcess().getLastTriggeredAt().toInstant()).isEqualTo(Instant.parse("2024-01-01T12:02:00Z"));
    }

    @Test
    void engineFailureRestoresLastTriggeredAt() {
        createScheduledProcess();
        runner.runOnce();
        OfficeProcess before = reloadProcess();
        OffsetDateTime previous = before.getLastTriggeredAt();

        clock.setInstant(Instant.parse("2024-01-01T12:02:30Z"));
        when(engineClient.startProcess(any(), any(), any(), any())).thenThrow(new EngineException("down"));

        runner.runOnce();

        OfficeProcess after = reloadProcess();
        assertThat(after.getLastTriggeredAt()).isEqualTo(previous);
        assertThat(dataManager.load(Digest.class).all().list()).isEmpty();
    }

    @Test
    void uniqueSlotPreventsSecondDigest() {
        createScheduledProcess();
        runner.runOnce();
        clock.setInstant(Instant.parse("2024-01-01T12:02:30Z"));
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-1", null, null, null, DigestCycleProcess.PROCESS_KEY, false));
        runner.runOnce();

        // Finish the first digest so the active-digest guard does not mask the slot uniqueness check,
        // then simulate a lost anchor (e.g. manual DB edit) so the same slot looks due again.
        Digest first = dataManager.load(Digest.class)
                .query("select d from editlab_Digest d where d.scheduledSlot is not null")
                .one();
        first.setStatus(DigestStatus.COMPLETED);
        dataManager.save(first);
        reset(engineClient);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());

        OfficeProcess row = reloadProcess();
        row.setLastTriggeredAt(OffsetDateTime.parse("2024-01-01T12:01:00Z"));
        dataManager.save(row);

        clock.setInstant(Instant.parse("2024-01-01T12:02:45Z"));
        runner.runOnce();

        verify(engineClient, never()).startProcess(any(), any(), any(), any());

        assertThat(dataManager.load(Digest.class)
                        .query("select d from editlab_Digest d where d.scheduledSlot is not null")
                        .list())
                .hasSize(1);
    }

    private void createScheduledProcess() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Runner IT");
        office.setSlug("runner-it-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());

        OfficeProcess row = dataManager.create(OfficeProcess.class);
        row.setOffice(office);
        row.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        row.setSubjectType(WorkSubjectType.DIGEST);
        row.setTriggerType(OfficeProcessTrigger.SCHEDULED);
        row.setCron("0 * * * * *");
        row.setActive(true);
        row = dataManager.save(row);
        officeProcessId = row.getId();
    }

    private OfficeProcess reloadProcess() {
        return dataManager.load(OfficeProcess.class).id(officeProcessId).one();
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant start) {
            this.instant = start;
        }

        void setInstant(Instant value) {
            this.instant = value;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    @org.springframework.boot.test.context.TestConfiguration
    static class FixedClockConfiguration {

        final MutableClock clock = new MutableClock(Instant.parse("2024-01-01T12:00:30Z"));

        @Bean
        ScheduledProcessClock scheduledProcessClock() {
            return clock::instant;
        }
    }
}