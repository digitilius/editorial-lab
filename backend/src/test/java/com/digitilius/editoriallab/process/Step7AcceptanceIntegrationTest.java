// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.validation.ArticleCycleBpmnValidator;
import com.digitilius.editoriallab.process.validation.BpmnXmlMutator;
import com.digitilius.editoriallab.service.ProcessVersionDeployResult;
import com.digitilius.editoriallab.service.ProcessVersionDeployService;
import com.digitilius.editoriallab.service.ProcessVersionService;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Track 7 acceptance: admin BPMN load, validate, save, deploy, and restart simulation against the real
 * Flowable engine. Uses the shared test database with mandatory snapshot restore after each test.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class Step7AcceptanceIntegrationTest extends AbstractEngineIntegrationTest {

    @Autowired
    ProcessVersionService processVersionService;

    @Autowired
    ProcessVersionDeployService processVersionDeployService;

    @Autowired
    ArticleCycleBpmnValidator articleCycleBpmnValidator;

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    ArticleCycleProcessStorageSeeder seeder;

    private UUID originalDeployedVersionId;
    private ProcessVersionStatus originalDeployedStatus;
    private ProcessVersionStatus originalV1Status;
    private int maxVersionNoBefore;
    private int versionCountBefore;

    private final List<UUID> versionsToRemove = new ArrayList<>();

    @BeforeEach
    void captureProcessStorageSnapshot() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion deployed = definition.getDeployedVersion();
        originalDeployedVersionId = deployed.getId();
        originalDeployedStatus = deployed.getStatus();
        if (deployed.getVersionNo() == 1) {
            originalV1Status = deployed.getStatus();
        } else {
            originalV1Status = loadVersion(definition.getId(), 1).getStatus();
        }
        maxVersionNoBefore = maxVersionNo(definition.getId());
        versionCountBefore = countVersions(definition.getId());
    }

    @AfterEach
    void restoreProcessStorageAndEngine() {
        try {
            ProcessDefinition definition = loadDefinition();
            ProcessVersion original = dataManager.load(ProcessVersion.class).id(originalDeployedVersionId).one();
            definition.setDeployedVersion(original);
            dataManager.save(definition);

            original = dataManager.load(ProcessVersion.class).id(originalDeployedVersionId).one();
            if (originalDeployedStatus != null && original.getStatus() != originalDeployedStatus) {
                original.setStatus(originalDeployedStatus);
                dataManager.save(original);
            }
            ProcessVersion v1 = loadVersion(definition.getId(), 1);
            if (originalV1Status != null && v1.getStatus() != originalV1Status) {
                v1.setStatus(originalV1Status);
                dataManager.save(v1);
            }

            if (!versionsToRemove.isEmpty()) {
                SaveContext removeContext = new SaveContext()
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
                for (UUID versionId : versionsToRemove) {
                    dataManager.load(ProcessVersion.class).id(versionId).optional()
                            .ifPresent(removeContext::removing);
                }
                dataManager.save(removeContext);
            }

            ProcessVersion redeployTarget = dataManager.load(ProcessVersion.class).id(originalDeployedVersionId).one();
            if (redeployTarget.getStatus() == ProcessVersionStatus.RETIRED) {
                redeployTarget.setStatus(ProcessVersionStatus.DEPLOYED);
                dataManager.save(redeployTarget);
            }

            processDeployer.forgetDeployments();
            if (originalDeployedVersionId != null) {
                processVersionDeployService.deployVersion(originalDeployedVersionId);
            }
        } finally {
            versionsToRemove.clear();
        }
    }

    @Test
    void track7Acceptance_adminBpmnLifecycleAndRestartPreservesDeploy() {
        // 1 — Load
        List<ProcessDefinition> defs = processVersionService.listDefinitions();
        assertThat(defs).anyMatch(d -> ArticleCycleProcess.PROCESS_KEY.equals(d.getKey()));
        ProcessDefinition def = defs.stream()
                .filter(d -> ArticleCycleProcess.PROCESS_KEY.equals(d.getKey()))
                .findFirst()
                .orElseThrow();
        UUID deployedId = def.getDeployedVersion().getId();
        String xml = processVersionService.loadBpmnXml(deployedId);
        assertThat(xml).isNotBlank();
        assertThat(dataManager.load(ProcessVersion.class).id(deployedId).one().getStatus())
                .isEqualTo(ProcessVersionStatus.DEPLOYED);

        // 2 — Edit (invalid draft, then valid mutation)
        String broken = BpmnXmlMutator.removeUserTask(xml, ArticleCycleProcess.TASK_DRAFT);
        assertThat(articleCycleBpmnValidator.validate(broken).hasErrors()).isTrue();
        ProcessVersion invalidDraft = processVersionService.saveNewVersion(def.getId(), broken, "invalid");
        versionsToRemove.add(invalidDraft.getId());
        assertThat(invalidDraft.getStatus()).isEqualTo(ProcessVersionStatus.DRAFT);
        assertThat(invalidDraft.getVersionNo()).isEqualTo(maxVersionNoBefore + 1);

        String edited = xml.replace(
                "name=\"Материал создан\"",
                "name=\"Материал создан step7-374\"");

        // 3 — Validate
        assertThat(articleCycleBpmnValidator.validate(edited).hasErrors()).isFalse();

        // 4 — Save
        ProcessVersion validated = processVersionService.saveNewVersion(def.getId(), edited, "step7 acceptance");
        versionsToRemove.add(validated.getId());
        assertThat(validated.getVersionNo()).isEqualTo(maxVersionNoBefore + 2);
        assertThat(validated.getStatus()).isEqualTo(ProcessVersionStatus.VALIDATED);
        String expectedDeploymentName = ArticleCycleProcess.deploymentNameForSha256(validated.getSha256());

        // 5 — Deploy
        ProcessVersionDeployResult result = processVersionDeployService.deployVersion(validated.getId());
        assertThat(result.dbUpdated()).isTrue();
        assertThat(loadDefinition().getDeployedVersion().getId()).isEqualTo(validated.getId());
        assertThat(dataManager.load(ProcessVersion.class).id(validated.getId()).one().getStatus())
                .isEqualTo(ProcessVersionStatus.DEPLOYED);
        assertThat(engineClient.findDeployments(tenant(), expectedDeploymentName)).isNotEmpty();

        // 6 — Restart simulation (D1)
        int countAfterDeploy = countVersions(def.getId());
        seeder.ensureSeeded();
        assertThat(countVersions(def.getId())).isEqualTo(countAfterDeploy);

        processDeployer.forgetDeployments();
        processDeployer.deployAllOffices();
        processDeployer.ensureDeployed(office.getId());

        assertThat(loadDefinition().getDeployedVersion().getId()).isEqualTo(validated.getId());
        assertThat(dataManager.load(ProcessVersion.class).id(validated.getId()).one().getStatus())
                .isEqualTo(ProcessVersionStatus.DEPLOYED);
        assertThat(engineClient.findDeployments(tenant(), expectedDeploymentName)).isNotEmpty();
        assertThat(processDeployer.deploymentName()).isEqualTo(expectedDeploymentName);

        var article = createArticle("step7 post-restart");
        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(processInstanceId).isNotNull();
        List<EngineProcessInstance> running =
                engineClient.findProcessInstances(tenant(), article.getId().toString());
        assertThat(running).extracting(EngineProcessInstance::id).containsExactly(processInstanceId);
        assertThat(activeTask(article).taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_DRAFT);

        assertThat(countVersions(def.getId())).isGreaterThanOrEqualTo(versionCountBefore + 2);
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

    private int countVersions(UUID definitionId) {
        Integer count = dataManager.loadValue(
                        "select count(pv) from editlab_ProcessVersion pv where pv.definition.id = :definitionId",
                        Integer.class)
                .parameter("definitionId", definitionId)
                .one();
        return count == null ? 0 : count;
    }

    private int maxVersionNo(UUID definitionId) {
        Integer max = dataManager.loadValue(
                        "select max(pv.versionNo) from editlab_ProcessVersion pv "
                                + "where pv.definition.id = :definitionId",
                        Integer.class)
                .parameter("definitionId", definitionId)
                .optional()
                .orElse(0);
        return max == null ? 0 : max;
    }
}