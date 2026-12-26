// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.service.ProcessVersionService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Guard of {@link ProcessDeployer}: the DB deployed version wins over the classpath BPMN.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:process_deployer_guard_it;DB_CLOSE_DELAY=-1",
        "editorial.engine.enabled=true"
})
class ProcessDeployerTest {

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    ProcessVersionService processVersionService;

    @Autowired
    DataManager dataManager;

    @MockitoBean
    EngineClient engineClient;

    private final List<UUID> versionsToRemove = new ArrayList<>();
    private UUID originalDeployedVersionId;
    private String classpathDeploymentName;
    private byte[] classpathBytes;

    @BeforeEach
    void setUp() throws Exception {
        classpathBytes = new ClassPathResource(ArticleCycleProcess.RESOURCE).getInputStream().readAllBytes();
        classpathDeploymentName = ArticleCycleProcess.deploymentNameForSha256(
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(classpathBytes)));
        originalDeployedVersionId = loadDefinition().getDeployedVersion().getId();
        processDeployer.forgetDeployments();
        reset(engineClient);
        when(engineClient.findDeployments(anyString(), anyString())).thenReturn(List.of());
        when(engineClient.deploy(anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> new EngineDeployment(
                        "dep", invocation.getArgument(1), invocation.getArgument(0)));
    }

    @AfterEach
    void cleanup() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion original = dataManager.load(ProcessVersion.class).id(originalDeployedVersionId).one();
        definition.setDeployedVersion(original);
        dataManager.save(definition);
        original = dataManager.load(ProcessVersion.class).id(originalDeployedVersionId).one();
        if (original.getStatus() != ProcessVersionStatus.DEPLOYED) {
            original.setStatus(ProcessVersionStatus.DEPLOYED);
            dataManager.save(original);
        }
        for (UUID versionId : versionsToRemove) {
            dataManager.load(ProcessVersion.class).id(versionId).optional().ifPresent(dataManager::remove);
        }
        versionsToRemove.clear();
        processDeployer.forgetDeployments();
    }

    @Test
    void seededDeployedVersionDeploysClasspathEquivalentName() {
        UUID officeId = UUID.randomUUID();

        processDeployer.ensureDeployed(officeId);

        verify(engineClient).deploy(
                eq(officeId.toString()), eq(classpathDeploymentName), eq(ArticleCycleProcess.RESOURCE_NAME), any());
        assertThat(processDeployer.deploymentName()).isEqualTo(classpathDeploymentName);
    }

    @Test
    void adminDeployedVersionWinsOverClasspath() {
        ProcessVersion v2 = deployAdminVersion();
        String v2Name = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());
        UUID officeId = UUID.randomUUID();

        processDeployer.ensureDeployed(officeId);

        ArgumentCaptor<byte[]> bytes = ArgumentCaptor.forClass(byte[].class);
        verify(engineClient).deploy(
                eq(officeId.toString()), eq(v2Name), eq(ArticleCycleProcess.RESOURCE_NAME), bytes.capture());
        assertThat(bytes.getValue()).isEqualTo(v2.getBpmnXml().getBytes(StandardCharsets.UTF_8));
        verify(engineClient, never()).deploy(
                eq(officeId.toString()), eq(classpathDeploymentName), anyString(), any());
        assertThat(processDeployer.deploymentName()).isEqualTo(v2Name);
    }

    @Test
    void startupAfterAdminDeployDoesNotRedeployClasspath() {
        ProcessVersion v2 = deployAdminVersion();
        String v2Name = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());

        processDeployer.deployAllOffices();

        verify(engineClient, never()).deploy(anyString(), eq(classpathDeploymentName), anyString(), any());
        // Every office known to the startup pass is ensured with the admin version name only.
        ArgumentCaptor<String> names = ArgumentCaptor.forClass(String.class);
        verify(engineClient, org.mockito.Mockito.atLeast(0))
                .deploy(anyString(), names.capture(), anyString(), any());
        assertThat(names.getAllValues()).allMatch(v2Name::equals);
    }

    @Test
    void cachedOfficeIsRecheckedWhenDeployedVersionChanges() {
        UUID officeId = UUID.randomUUID();
        processDeployer.ensureDeployed(officeId);
        verify(engineClient).deploy(eq(officeId.toString()), eq(classpathDeploymentName), anyString(), any());

        // Same target: cached, no second engine lookup.
        processDeployer.ensureDeployed(officeId);
        verify(engineClient).findDeployments(eq(officeId.toString()), eq(classpathDeploymentName));

        ProcessVersion v2 = deployAdminVersion();
        String v2Name = ArticleCycleProcess.deploymentNameForSha256(v2.getSha256());
        processDeployer.ensureDeployed(officeId);
        verify(engineClient).deploy(eq(officeId.toString()), eq(v2Name), anyString(), any());
    }

    @Test
    void officeWithTranslationProcessDeploysTranslationBpmnFromStorage() throws Exception {
        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", TranslationCycleProcess.PROCESS_KEY)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("deployedVersion", FetchPlan.BASE))
                .one();
        ProcessVersion deployed = definition.getDeployedVersion();
        assertThat(deployed).isNotNull();
        byte[] expectedBytes = deployed.getBpmnXml().getBytes(StandardCharsets.UTF_8);
        String deploymentName = TranslationCycleProcess.deploymentNameForSha256(deployed.getSha256());

        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Translation deploy office");
        office.setSlug("pd-translation-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);

        OfficeProcess translation = dataManager.create(OfficeProcess.class);
        translation.setOffice(office);
        translation.setProcessKey(TranslationCycleProcess.PROCESS_KEY);
        translation.setSubjectType(WorkSubjectType.ARTICLE);
        translation.setTriggerType(OfficeProcessTrigger.MANUAL);
        translation.setActive(true);
        dataManager.save(translation);

        UUID officeId = office.getId();
        processDeployer.ensureDeployed(officeId);

        ArgumentCaptor<byte[]> bytes = ArgumentCaptor.forClass(byte[].class);
        verify(engineClient).deploy(
                eq(officeId.toString()),
                eq(deploymentName),
                eq(TranslationCycleProcess.RESOURCE_NAME),
                bytes.capture());
        assertThat(bytes.getValue()).isEqualTo(expectedBytes);

        dataManager.remove(translation);
        dataManager.remove(office);
    }

    @Test
    void officeWithDigestKeyDeploysStoredDigestVersionAndMvpWhenConfigured() throws Exception {
        byte[] digestBytes = new ClassPathResource(DigestCycleProcess.RESOURCE).getInputStream().readAllBytes();
        String digestSha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(digestBytes));
        String digestDeploymentName = DigestCycleProcess.deploymentNameForSha256(digestSha256);

        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Multi-key office");
        office.setSlug("pd-multi-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);

        OfficeProcess digest = dataManager.create(OfficeProcess.class);
        digest.setOffice(office);
        digest.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        digest.setSubjectType(WorkSubjectType.DIGEST);
        digest.setTriggerType(OfficeProcessTrigger.MANUAL);
        digest.setActive(true);
        dataManager.save(digest);

        UUID officeId = office.getId();
        processDeployer.ensureDeployed(officeId);

        ArgumentCaptor<byte[]> digestBytesCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(engineClient).deploy(
                eq(officeId.toString()),
                eq(digestDeploymentName),
                eq(DigestCycleProcess.RESOURCE_NAME),
                digestBytesCaptor.capture());
        assertThat(digestBytesCaptor.getValue()).isEqualTo(digestBytes);
        verify(engineClient).deploy(
                eq(officeId.toString()), eq(classpathDeploymentName), eq(ArticleCycleProcess.RESOURCE_NAME), any());

        dataManager.remove(digest);
        dataManager.remove(office);
    }

    @Test
    void nullDeployedPointerFallsBackToClasspath() {
        ProcessDefinition definition = loadDefinition();
        definition.setDeployedVersion(null);
        dataManager.save(definition);
        UUID officeId = UUID.randomUUID();

        processDeployer.ensureDeployed(officeId);

        verify(engineClient).deploy(
                eq(officeId.toString()), eq(classpathDeploymentName), eq(ArticleCycleProcess.RESOURCE_NAME), any());
    }

    private ProcessVersion deployAdminVersion() {
        ProcessDefinition definition = loadDefinition();
        ProcessVersion v1 = loadVersion(definition.getId(), 1);
        String mutated = v1.getBpmnXml().replace(
                "name=\"Материал создан\"", "name=\"Материал создан guard\"");
        ProcessVersion v2 = processVersionService.saveNewVersion(definition.getId(), mutated, "guard test");
        versionsToRemove.add(v2.getId());
        assertThat(v2.getStatus()).isEqualTo(ProcessVersionStatus.VALIDATED);
        definition = loadDefinition();
        v1 = loadVersion(definition.getId(), 1);
        v1.setStatus(ProcessVersionStatus.RETIRED);
        dataManager.save(v1);
        v2.setStatus(ProcessVersionStatus.DEPLOYED);
        dataManager.save(v2);
        definition.setDeployedVersion(v2);
        dataManager.save(definition);
        return dataManager.load(ProcessVersion.class).id(v2.getId()).one();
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
