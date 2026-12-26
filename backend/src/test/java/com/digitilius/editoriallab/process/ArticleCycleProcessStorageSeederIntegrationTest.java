// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:process_storage_seeder_it;DB_CLOSE_DELAY=-1"
})
class ArticleCycleProcessStorageSeederIntegrationTest {

    private static final String IDX_VERSION_DEFINITION_NUMBER =
            "IDX_UNQ_EDITLAB_PROCESS_VERSION_DEFINITION_NUMBER";

    @Autowired
    ArticleCycleProcessStorageSeeder seeder;

    @Autowired
    DataManager dataManager;

    @Test
    void applicationStartupSeedsGlossaryTermApprovalDeployedV1() {
        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", GlossaryTermApprovalProcess.PROCESS_KEY)
                .one();
        List<ProcessVersion> versions = loadVersions(definition.getId());
        assertThat(versions).hasSize(1);
        ProcessVersion v1 = versions.getFirst();
        assertThat(v1.getStatus()).isEqualTo(ProcessVersionStatus.DEPLOYED);
        byte[] bytes = ArticleCycleProcessStorageSeeder.loadClasspathBpmnBytes(GlossaryTermApprovalProcess.RESOURCE);
        assertThat(v1.getSha256()).isEqualTo(ArticleCycleProcessStorageSeeder.sha256Hex(bytes));
        byte[] docs = ArticleCycleProcessStorageSeeder.loadClasspathBpmnBytes(GlossaryTermApprovalProcess.RESOURCE);
        assertThat(v1.getSha256()).isEqualTo(ArticleCycleProcessStorageSeeder.sha256Hex(docs));
    }

    @Test
    void applicationStartupSeedsDigestCycleDeployedV1() {
        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", DigestCycleProcess.PROCESS_KEY)
                .one();
        List<ProcessVersion> versions = loadVersions(definition.getId());
        assertThat(versions).hasSize(1);
        ProcessVersion v1 = versions.getFirst();
        assertThat(v1.getStatus()).isEqualTo(ProcessVersionStatus.DEPLOYED);
        ProcessDefinition reloaded = dataManager.load(ProcessDefinition.class).id(definition.getId()).one();
        assertThat(reloaded.getDeployedVersion()).isNotNull();
        assertThat(reloaded.getDeployedVersion().getId()).isEqualTo(v1.getId());

        byte[] bytes = ArticleCycleProcessStorageSeeder.loadClasspathBpmnBytes(DigestCycleProcess.RESOURCE);
        assertThat(v1.getSha256()).isEqualTo(ArticleCycleProcessStorageSeeder.sha256Hex(bytes));
    }

    @Test
    void applicationStartupSeedsTranslationCycleDeployedV1() {
        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", TranslationCycleProcess.PROCESS_KEY)
                .one();
        List<ProcessVersion> versions = loadVersions(definition.getId());
        assertThat(versions).hasSize(1);
        ProcessVersion v1 = versions.getFirst();
        assertThat(v1.getStatus()).isEqualTo(ProcessVersionStatus.DEPLOYED);
        ProcessDefinition reloaded = dataManager.load(ProcessDefinition.class).id(definition.getId()).one();
        assertThat(reloaded.getDeployedVersion()).isNotNull();
        assertThat(reloaded.getDeployedVersion().getId()).isEqualTo(v1.getId());

        byte[] bytes = ArticleCycleProcessStorageSeeder.loadClasspathBpmnBytes(TranslationCycleProcess.RESOURCE);
        assertThat(v1.getSha256()).isEqualTo(ArticleCycleProcessStorageSeeder.sha256Hex(bytes));
    }

    @Test
    void applicationStartupSeedsMvpArticleCycle() {
        ProcessDefinition definition = loadDefinition();
        assertThat(definition.getKey()).isEqualTo(ArticleCycleProcess.PROCESS_KEY);
        assertThat(definition.getName()).isEqualTo(ArticleCycleProcessStorageSeeder.MVP_DEFINITION_NAME);

        List<ProcessVersion> versions = loadVersions(definition.getId());
        assertThat(versions).hasSize(1);
        ProcessVersion v1 = versions.getFirst();
        assertThat(v1.getVersionNo()).isEqualTo(1);
        assertThat(v1.getStatus()).isEqualTo(ProcessVersionStatus.DEPLOYED);
        assertThat(v1.getDeployedAt()).isNotNull();

        ProcessDefinition reloaded = dataManager.load(ProcessDefinition.class).id(definition.getId()).one();
        assertThat(reloaded.getDeployedVersion()).isNotNull();
        assertThat(reloaded.getDeployedVersion().getId()).isEqualTo(v1.getId());
    }

    @Test
    void ensureSeededIsIdempotent() {
        ProcessDefinition before = loadDefinition();
        UUID definitionId = before.getId();
        List<UUID> versionIds = loadVersions(definitionId).stream().map(ProcessVersion::getId).toList();

        seeder.ensureSeeded();
        seeder.ensureSeeded();

        assertThat(loadDefinition().getId()).isEqualTo(definitionId);
        assertThat(loadVersions(definitionId).stream().map(ProcessVersion::getId).toList())
                .containsExactlyElementsOf(versionIds);
        assertThat(loadVersions(definitionId)).hasSize(1);
    }

    @Test
    void sha256MatchesClasspathBytes() {
        ProcessVersion v1 = loadVersions(loadDefinition().getId()).getFirst();
        byte[] bytes = ArticleCycleProcessStorageSeeder.loadClasspathBpmnBytes();
        String expectedHex = ArticleCycleProcessStorageSeeder.sha256Hex(bytes);
        assertThat(v1.getSha256()).isEqualTo(expectedHex);
        assertThat(v1.getSha256()).hasSize(64);

        String deploymentName = ArticleCycleProcess.DEPLOYMENT_PREFIX + expectedHex.substring(0, 12);
        assertThat(deploymentName).isEqualTo(
                ArticleCycleProcess.DEPLOYMENT_PREFIX + v1.getSha256().substring(0, 12));
    }

    @Test
    void duplicateVersionNoRejected() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion duplicate = dataManager.create(ProcessVersion.class);
        duplicate.setDefinition(definition);
        duplicate.setVersionNo(1);
        duplicate.setBpmnXml("<definitions/>");
        duplicate.setSha256("0".repeat(64));
        duplicate.setStatus(ProcessVersionStatus.DRAFT);

        try {
            assertThatThrownBy(() -> dataManager.save(duplicate))
                    .isInstanceOf(RuntimeException.class)
                    .matches(ArticleCycleProcessStorageSeederIntegrationTest::isVersionNumberUniqueViolation);
        } finally {
            ProcessVersion persisted = dataManager.load(ProcessVersion.class).id(duplicate.getId()).optional().orElse(null);
            if (persisted != null) {
                dataManager.save(new SaveContext()
                        .removing(persisted)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
        }
    }

    private static boolean isVersionNumberUniqueViolation(Throwable thrown) {
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return IDX_VERSION_DEFINITION_NUMBER.equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }

    private ProcessDefinition loadDefinition() {
        return dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                .one();
    }

    private List<ProcessVersion> loadVersions(UUID definitionId) {
        return dataManager.load(ProcessVersion.class)
                .query("select pv from editlab_ProcessVersion pv where pv.definition.id = :definitionId")
                .parameter("definitionId", definitionId)
                .list();
    }
}