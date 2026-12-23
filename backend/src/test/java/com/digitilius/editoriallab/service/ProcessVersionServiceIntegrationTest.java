// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.BpmnLineDiff;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:process_version_service_it;DB_CLOSE_DELAY=-1"
})
class ProcessVersionServiceIntegrationTest {

    @Autowired
    ProcessVersionService processVersionService;

    @Autowired
    DataManager dataManager;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final List<UUID> versionsToRemove = new ArrayList<>();
    private UUID originalDeployedVersionId;

    @AfterEach
    void cleanupCreatedVersions() {
        ProcessDefinition definition = loadDefinition();
        if (originalDeployedVersionId != null) {
            ProcessVersion deployed = dataManager.load(ProcessVersion.class)
                    .id(originalDeployedVersionId)
                    .optional()
                    .orElse(null);
            definition.setDeployedVersion(deployed);
            dataManager.save(definition);
        }
        if (!versionsToRemove.isEmpty()) {
            SaveContext removeContext = new SaveContext()
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            for (UUID versionId : versionsToRemove) {
                dataManager.load(ProcessVersion.class).id(versionId).optional()
                        .ifPresent(removeContext::removing);
            }
            dataManager.save(removeContext);
            versionsToRemove.clear();
        }
        originalDeployedVersionId = null;
    }

    @Test
    void saveValidModifiedXmlCreatesValidatedVersion() throws Exception {
        ProcessDefinition definition = loadDefinition();
        originalDeployedVersionId = definition.getDeployedVersion() != null
                ? definition.getDeployedVersion().getId()
                : null;

        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        String mutated = v1.getBpmnXml().replace(
                "name=\"Материал создан\"", "name=\"Материал создан test\"");

        ProcessVersion v2 = processVersionService.saveNewVersion(definition.getId(), mutated, "test comment");
        versionsToRemove.add(v2.getId());

        assertThat(v2.getVersionNo()).isEqualTo(2);
        assertThat(v2.getStatus()).isEqualTo(ProcessVersionStatus.VALIDATED);
        assertThat(v2.getValidatedAt()).isNotNull();
        assertThat(v2.getComment()).isEqualTo("test comment");

        JsonNode validation = objectMapper.readTree(v2.getValidationResult());
        assertThat(validation.get("errors")).isEmpty();
    }

    @Test
    void saveInvalidXmlCreatesDraftWithoutValidatedAt() throws Exception {
        ProcessDefinition definition = loadDefinition();
        String invalid = "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\"/>";

        ProcessVersion saved = processVersionService.saveNewVersion(definition.getId(), invalid, null);
        versionsToRemove.add(saved.getId());

        assertThat(saved.getStatus()).isEqualTo(ProcessVersionStatus.DRAFT);
        assertThat(saved.getValidatedAt()).isNull();

        JsonNode validation = objectMapper.readTree(saved.getValidationResult());
        assertThat(validation.get("errors")).isNotEmpty();
    }

    @Test
    void blankXmlRejected() {
        ProcessDefinition definition = loadDefinition();
        assertThatThrownBy(() -> processVersionService.saveNewVersion(definition.getId(), "  ", null))
                .isInstanceOf(ProcessVersionException.class)
                .extracting(e -> ((ProcessVersionException) e).getCode())
                .isEqualTo(ProcessVersionException.Code.BLANK_XML);
    }

    @Test
    void diffWithPreviousForVersionTwo() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        String mutated = v1.getBpmnXml().replace(
                "name=\"Приёмка и разбор смысла\"", "name=\"Приёмка и разбор смысла test\"");
        ProcessVersion v2 = processVersionService.saveNewVersion(definition.getId(), mutated, null);
        versionsToRemove.add(v2.getId());

        String diff = processVersionService.diffWithPrevious(v2.getId());
        assertThat(diff).isNotEqualTo(BpmnLineDiff.NO_DIFFERENCES);
        assertThat(diff).contains("-").contains("+");
    }

    @Test
    void versionOneClasspathDiffWhenUnchangedMatchesSeed() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion v1 = loadVersion(definition.getId(), 1);

        String diff = processVersionService.diffWithClasspathSeed(v1.getBpmnXml());
        assertThat(diff).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);

        String previousDiff = processVersionService.diffWithPrevious(v1.getId());
        assertThat(previousDiff).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);
    }

    private ProcessDefinition loadDefinition() {
        return dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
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
