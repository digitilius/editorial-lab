// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineDeployment;
import com.digitilius.editoriallab.process.EngineException;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:process_version_deploy_it;DB_CLOSE_DELAY=-1",
        "editorial.engine.enabled=true"
})
class ProcessVersionDeployServiceIntegrationTest {

    @Autowired
    ProcessVersionDeployService processVersionDeployService;

    @Autowired
    ProcessVersionService processVersionService;

    @Autowired
    DataManager dataManager;

    @MockitoBean
    EngineClient engineClient;

    private final List<UUID> versionsToRemove = new ArrayList<>();
    private final List<UUID> officesToRemove = new ArrayList<>();
    private UUID originalDeployedVersionId;
    private ProcessVersionStatus originalV1Status;
    private UUID originalDigestDeployedVersionId;
    private UUID digestDefinitionId;

    @AfterEach
    void cleanup() {
        if (digestDefinitionId != null) {
            ProcessDefinition digestDef = dataManager.load(ProcessDefinition.class).id(digestDefinitionId).one();
            ProcessVersion deployed = originalDigestDeployedVersionId == null
                    ? null
                    : dataManager.load(ProcessVersion.class).id(originalDigestDeployedVersionId).optional().orElse(null);
            digestDef.setDeployedVersion(deployed);
            dataManager.save(digestDef);
            digestDefinitionId = null;
            originalDigestDeployedVersionId = null;
        }
        ProcessDefinition definition = loadDefinition();
        if (originalDeployedVersionId != null) {
            ProcessVersion deployed = dataManager.load(ProcessVersion.class)
                    .id(originalDeployedVersionId)
                    .optional()
                    .orElse(null);
            definition.setDeployedVersion(deployed);
            dataManager.save(definition);
            ProcessVersion v1 = loadVersion(definition.getId(), 1);
            if (originalV1Status != null) {
                v1.setStatus(originalV1Status);
                dataManager.save(v1);
            }
        }
        if (!versionsToRemove.isEmpty() || !officesToRemove.isEmpty()) {
            SaveContext removeContext = new SaveContext()
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            for (UUID versionId : versionsToRemove) {
                dataManager.load(ProcessVersion.class).id(versionId).optional()
                        .ifPresent(removeContext::removing);
            }
            for (UUID officeId : officesToRemove) {
                dataManager.load(EditorialOffice.class).id(officeId).optional()
                        .ifPresent(removeContext::removing);
            }
            dataManager.save(removeContext);
            versionsToRemove.clear();
            officesToRemove.clear();
        }
        originalDeployedVersionId = null;
        originalV1Status = null;
    }

    @Test
    void deployValidatedV2TargetsActiveOfficesUsingProcessKey() {
        ProcessDefinition definition = loadDefinition();
        originalDeployedVersionId = definition.getDeployedVersion().getId();
        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        originalV1Status = v1.getStatus();

        EditorialOffice active = createOffice(EditorialOfficeStatus.ACTIVE, "deploy-active");
        EditorialOffice suspended = createOffice(EditorialOfficeStatus.SUSPENDED, "deploy-suspended");

        ProcessVersion v2 = saveValidatedV2(definition);
        String expectedName = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());

        when(engineClient.findDeployments(anyString(), eq(expectedName))).thenReturn(List.of());
        when(engineClient.deploy(anyString(), eq(expectedName), anyString(), any()))
                .thenReturn(new EngineDeployment("dep-1", expectedName, active.getId().toString()));

        ProcessVersionDeployResult result = processVersionDeployService.deployVersion(v2.getId());

        assertThat(result.dbUpdated()).isTrue();
        assertThat(result.offices()).extracting(ProcessVersionDeployResult.OfficeDeployOutcome::officeId)
                .contains(active.getId())
                .doesNotContain(suspended.getId());

        verify(engineClient, never()).deploy(eq(suspended.getId().toString()), anyString(), anyString(), any());

        ProcessDefinition reloaded = loadDefinition();
        assertThat(reloaded.getDeployedVersion().getId()).isEqualTo(v2.getId());

        ProcessVersion reloadedV2 = dataManager.load(ProcessVersion.class).id(v2.getId()).one();
        assertThat(reloadedV2.getStatus()).isEqualTo(ProcessVersionStatus.DEPLOYED);
        assertThat(reloadedV2.getDeployedAt()).isNotNull();
        assertThat(reloadedV2.getDeployedBy()).isNotNull();

        ProcessVersion reloadedV1 = loadVersion(definition.getId(), 1);
        assertThat(reloadedV1.getStatus()).isEqualTo(ProcessVersionStatus.RETIRED);
    }

    @Test
    void activeOfficeWithoutProcessKeyIsNotDeployed() {
        ProcessDefinition definition = loadDefinition();
        originalDeployedVersionId = definition.getDeployedVersion().getId();
        originalV1Status = loadVersion(definition.getId(), 1).getStatus();

        EditorialOffice excluded = createOffice(EditorialOfficeStatus.ACTIVE, "deploy-excluded");
        deactivateMvpProcess(excluded);

        ProcessVersion v2 = saveValidatedV2(definition);
        String expectedName = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());
        when(engineClient.findDeployments(anyString(), eq(expectedName))).thenReturn(List.of());
        when(engineClient.deploy(anyString(), eq(expectedName), anyString(), any()))
                .thenReturn(new EngineDeployment("dep", expectedName, "t"));

        ProcessVersionDeployResult result = processVersionDeployService.deployVersion(v2.getId());

        assertThat(result.offices()).extracting(ProcessVersionDeployResult.OfficeDeployOutcome::officeId)
                .doesNotContain(excluded.getId());
    }

    @Test
    void deployWithNoTargetOfficesStillUpdatesCatalog() {
        ProcessDefinition digestDef = dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", DigestCycleProcess.PROCESS_KEY)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("deployedVersion", FetchPlan.BASE))
                .optional()
                .orElseThrow();
        digestDefinitionId = digestDef.getId();
        originalDigestDeployedVersionId =
                digestDef.getDeployedVersion() != null ? digestDef.getDeployedVersion().getId() : null;
        String bpmn;
        try {
            bpmn = new String(
                    getClass().getClassLoader().getResourceAsStream("process/bpms-digest.bpmn").readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        ProcessVersion version = processVersionService.saveNewVersion(digestDef.getId(), bpmn, "digest deploy");
        versionsToRemove.add(version.getId());
        assertThat(version.getStatus()).isEqualTo(ProcessVersionStatus.VALIDATED);

        ProcessVersionDeployResult result = processVersionDeployService.deployVersion(version.getId());
        assertThat(result.noActiveOffices()).isTrue();
        assertThat(result.dbUpdated()).isTrue();
        assertThat(result.offices()).isEmpty();
        verify(engineClient, never()).deploy(anyString(), anyString(), anyString(), any());

        ProcessDefinition reloaded = dataManager.load(ProcessDefinition.class).id(digestDef.getId()).one();
        assertThat(reloaded.getDeployedVersion().getId()).isEqualTo(version.getId());
    }

    @Test
    void partialEngineFailureDoesNotUpdateDatabase() {
        ProcessDefinition definition = loadDefinition();
        originalDeployedVersionId = definition.getDeployedVersion().getId();
        originalV1Status = loadVersion(definition.getId(), 1).getStatus();

        EditorialOffice activeOne = createOffice(EditorialOfficeStatus.ACTIVE, "deploy-a");
        EditorialOffice activeTwo = createOffice(EditorialOfficeStatus.ACTIVE, "deploy-b");
        ProcessVersion v2 = saveValidatedV2(definition);
        String expectedName = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());

        when(engineClient.findDeployments(anyString(), eq(expectedName))).thenReturn(List.of());
        when(engineClient.deploy(anyString(), eq(expectedName), anyString(), any()))
                .thenAnswer(invocation -> {
                    String tenant = invocation.getArgument(0);
                    if (activeTwo.getId().toString().equals(tenant)) {
                        throw new EngineException("engine refused");
                    }
                    return new EngineDeployment("ok", expectedName, tenant);
                });

        ProcessVersionDeployResult result = processVersionDeployService.deployVersion(v2.getId());

        assertThat(result.dbUpdated()).isFalse();
        assertThat(loadDefinition().getDeployedVersion().getId()).isEqualTo(originalDeployedVersionId);
        assertThat(loadVersion(definition.getId(), 1).getStatus()).isEqualTo(originalV1Status);
    }

    @Test
    void draftVersionRefused() {
        ProcessDefinition definition = loadDefinition();
        String invalid = "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\"/>";
        ProcessVersion draft = processVersionService.saveNewVersion(definition.getId(), invalid, null);
        versionsToRemove.add(draft.getId());

        assertThatThrownBy(() -> processVersionDeployService.deployVersion(draft.getId()))
                .isInstanceOf(ProcessVersionDeployException.class)
                .extracting(e -> ((ProcessVersionDeployException) e).getCode())
                .isEqualTo(ProcessVersionDeployException.Code.ILLEGAL_STATUS);
    }

    @Test
    void retiredVersionCannotBeRedeployed() {
        ProcessDefinition definition = loadDefinition();
        originalDeployedVersionId = definition.getDeployedVersion().getId();
        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        originalV1Status = v1.getStatus();

        createOffice(EditorialOfficeStatus.ACTIVE, "deploy-retire");
        ProcessVersion v2 = saveValidatedV2(definition);
        String expectedName = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());
        when(engineClient.findDeployments(anyString(), eq(expectedName))).thenReturn(List.of());
        when(engineClient.deploy(anyString(), eq(expectedName), anyString(), any()))
                .thenReturn(new EngineDeployment("dep", expectedName, "tenant"));

        processVersionDeployService.deployVersion(v2.getId());

        assertThat(loadVersion(definition.getId(), 1).getStatus()).isEqualTo(ProcessVersionStatus.RETIRED);

        assertThatThrownBy(() -> processVersionDeployService.deployVersion(v1.getId()))
                .isInstanceOf(ProcessVersionDeployException.class)
                .extracting(e -> ((ProcessVersionDeployException) e).getCode())
                .isEqualTo(ProcessVersionDeployException.Code.ILLEGAL_STATUS);
    }

    private ProcessVersion saveValidatedV2(ProcessDefinition definition) {
        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        String mutated = v1.getBpmnXml().replace(
                "name=\"Материал создан\"", "name=\"Материал создан deploy-it\"");
        ProcessVersion v2 = processVersionService.saveNewVersion(definition.getId(), mutated, "deploy test");
        versionsToRemove.add(v2.getId());
        assertThat(v2.getStatus()).isEqualTo(ProcessVersionStatus.VALIDATED);
        return v2;
    }

    private void deactivateMvpProcess(EditorialOffice office) {
        OfficeProcess row = dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :id and op.processKey = :key")
                .parameter("id", office.getId())
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                .one();
        row.setActive(false);
        dataManager.save(row);
    }

    private EditorialOffice createOffice(EditorialOfficeStatus status, String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Office " + slugSuffix);
        office.setSlug("pv-deploy-" + slugSuffix + "-" + System.nanoTime());
        office.setStatus(status);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());
        return office;
    }

    private ProcessDefinition loadDefinition() {
        return dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("deployedVersion", FetchPlan.BASE))
                .one();
    }

    private ProcessVersion loadVersion(UUID definitionId, int versionNo) {
        return dataManager.load(ProcessVersion.class)
                .query("select pv from editlab_ProcessVersion pv "
                        + "where pv.definition.id = :definitionId and pv.versionNo = :versionNo")
                .parameter("definitionId", definitionId)
                .parameter("versionNo", versionNo)
                .one();
    }
}
