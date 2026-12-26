// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.data.PersistenceHints;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:digest_process_starter_it;DB_CLOSE_DELAY=-1",
        "editorial.engine.enabled=true"
})
class DigestProcessStarterIntegrationTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    DigestProcessStarter digestProcessStarter;

    @MockitoBean
    EngineClient engineClient;

    @MockitoBean
    ProcessDeployer processDeployer;

    private final List<UUID> officesToRemove = new ArrayList<>();
    private final List<UUID> digestsToRemove = new ArrayList<>();
    private EditorialOffice office;
    private OfficeProcess officeProcess;

    @BeforeEach
    void setUp() {
        reset(engineClient, processDeployer);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());
    }

    @AfterEach
    void cleanup() {
        var ctx = new io.jmix.core.SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
        for (UUID digestId : digestsToRemove) {
            dataManager.load(Digest.class).id(digestId).optional().ifPresent(ctx::removing);
        }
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
        digestsToRemove.clear();
        officesToRemove.clear();
    }

    @Test
    void skipWhenActiveCollectingDigest() {
        seedOfficeProcess();
        Digest active = createDigest(DigestStatus.COLLECTING);

        DigestLaunchOutcome outcome = digestProcessStarter.startManual(office.getId(), DigestCycleProcess.PROCESS_KEY);

        assertThat(outcome).isInstanceOf(DigestLaunchOutcome.SkippedActiveDigest.class);
        verify(engineClient, never()).startProcess(any(), any(), any(), any());
        assertThat(dataManager.load(Digest.class).all().list()).hasSize(1);
        assertThat(dataManager.load(Digest.class).id(active.getId()).one().getId()).isEqualTo(active.getId());
    }

    @Test
    void completedDigestDoesNotBlock() {
        seedOfficeProcess();
        createDigest(DigestStatus.COMPLETED);
        when(engineClient.startProcess(eq(DigestCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-ok", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        DigestLaunchOutcome outcome = digestProcessStarter.startManual(office.getId(), DigestCycleProcess.PROCESS_KEY);

        assertThat(outcome).isInstanceOf(DigestLaunchOutcome.Started.class);
        verify(engineClient).startProcess(eq(DigestCycleProcess.PROCESS_KEY), any(), any(), any());
    }

    @Test
    void scheduledStartPersistsDigestAndProcessInstance() {
        seedOfficeProcess();
        Instant slot = Instant.parse("2024-06-01T10:00:00Z");
        when(engineClient.startProcess(eq(DigestCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-sched", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        DigestLaunchOutcome outcome = digestProcessStarter.startScheduled(officeProcess.getId(), slot);

        assertThat(outcome).isInstanceOf(DigestLaunchOutcome.Started.class);
        UUID digestId = ((DigestLaunchOutcome.Started) outcome).digestId();
        Digest digest = dataManager.load(Digest.class).id(digestId).one();
        digestsToRemove.add(digestId);
        assertThat(digest.getStatus()).isEqualTo(DigestStatus.COLLECTING);
        assertThat(digest.getOffice().getId()).isEqualTo(office.getId());
        assertThat(digest.getProcessKey()).isEqualTo(DigestCycleProcess.PROCESS_KEY);
        assertThat(digest.getScheduledSlot()).isEqualTo(slot.atOffset(ZoneOffset.UTC));
        assertThat(digest.getProcessInstanceId()).isEqualTo("pi-sched");

        ArgumentCaptor<String> businessKey = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> tenantId = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, String>> variables = ArgumentCaptor.forClass(Map.class);
        verify(engineClient).startProcess(
                eq(DigestCycleProcess.PROCESS_KEY),
                businessKey.capture(),
                tenantId.capture(),
                variables.capture());
        assertThat(businessKey.getValue()).isEqualTo(digestId.toString());
        assertThat(tenantId.getValue()).isEqualTo(office.getId().toString());
        assertThat(variables.getValue())
                .containsEntry(DigestCycleProcess.VAR_DIGEST_ID, digestId.toString())
                .containsEntry(DigestCycleProcess.VAR_OFFICE_ID, office.getId().toString());
    }

    @Test
    void engineFailureRemovesDigest() {
        seedOfficeProcess();
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenThrow(new EngineException("down"));

        DigestLaunchOutcome outcome = digestProcessStarter.startManual(office.getId(), DigestCycleProcess.PROCESS_KEY);

        assertThat(outcome).isInstanceOf(DigestLaunchOutcome.FailedEngine.class);
        assertThat(dataManager.load(Digest.class)
                .query("select d from editlab_Digest d where d.office.id = :id")
                .parameter("id", office.getId())
                .list()).isEmpty();
    }

    @Test
    void manualStartDoesNotTouchLastTriggeredAt() {
        seedOfficeProcess();
        OffsetDateTime anchor = OffsetDateTime.parse("2024-01-01T00:00:00Z");
        officeProcess.setLastTriggeredAt(anchor);
        officeProcess = dataManager.save(officeProcess);
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-m", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        digestProcessStarter.startManual(office.getId(), DigestCycleProcess.PROCESS_KEY);

        OfficeProcess reloaded = dataManager.load(OfficeProcess.class).id(officeProcess.getId()).one();
        assertThat(reloaded.getLastTriggeredAt()).isEqualTo(anchor);
    }

    private void seedOfficeProcess() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Digest starter IT");
        office.setSlug("digest-starter-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());

        officeProcess = dataManager.create(OfficeProcess.class);
        officeProcess.setOffice(office);
        officeProcess.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        officeProcess.setSubjectType(WorkSubjectType.DIGEST);
        officeProcess.setTriggerType(OfficeProcessTrigger.SCHEDULED);
        officeProcess.setCron("0 * * * * *");
        officeProcess.setActive(true);
        officeProcess = dataManager.save(officeProcess);
    }

    private Digest createDigest(DigestStatus status) {
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        digest.setStatus(status);
        digest = dataManager.save(digest);
        digestsToRemove.add(digest.getId());
        return digest;
    }
}