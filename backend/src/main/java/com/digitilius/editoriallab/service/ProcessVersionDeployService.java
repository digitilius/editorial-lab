// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.process.ArticleCycleDeployment;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineException;
import com.digitilius.editoriallab.process.EngineProperties;
import com.digitilius.editoriallab.process.ProcessDeployer;
import com.digitilius.editoriallab.process.validation.ArticleCycleBpmnValidator;
import com.digitilius.editoriallab.process.validation.BpmnValidationResult;
import com.digitilius.editoriallab.security.CurrentUserService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service("editlab_ProcessVersionDeployService")
public class ProcessVersionDeployService {

    private final DataManager dataManager;
    private final EngineClient engineClient;
    private final EngineProperties engineProperties;
    private final CurrentUserService currentUserService;
    private final ArticleCycleBpmnValidator articleCycleBpmnValidator;
    private final ProcessDeployer processDeployer;

    public ProcessVersionDeployService(DataManager dataManager,
                                       EngineClient engineClient,
                                       EngineProperties engineProperties,
                                       CurrentUserService currentUserService,
                                       ArticleCycleBpmnValidator articleCycleBpmnValidator,
                                       ProcessDeployer processDeployer) {
        this.dataManager = dataManager;
        this.engineClient = engineClient;
        this.engineProperties = engineProperties;
        this.currentUserService = currentUserService;
        this.articleCycleBpmnValidator = articleCycleBpmnValidator;
        this.processDeployer = processDeployer;
    }

    public ProcessVersionDeployResult deployVersion(UUID versionId) {
        if (!engineProperties.isEnabled()) {
            throw new ProcessVersionDeployException(ProcessVersionDeployException.Code.ENGINE_DISABLED);
        }

        ProcessVersion version = dataManager.load(ProcessVersion.class)
                .id(versionId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("definition", FetchPlan.BASE)
                        .add("definition.deployedVersion", FetchPlan.BASE))
                .optional()
                .orElseThrow(() -> new ProcessVersionDeployException(
                        ProcessVersionDeployException.Code.VERSION_NOT_FOUND));

        String bpmnXml = version.getBpmnXml();
        String sha256 = version.getSha256();
        if (bpmnXml == null || bpmnXml.isBlank() || sha256 == null || sha256.isBlank()) {
            throw new ProcessVersionDeployException(ProcessVersionDeployException.Code.VERSION_NOT_FOUND);
        }

        ProcessVersionStatus status = version.getStatus();
        if (status != ProcessVersionStatus.VALIDATED && status != ProcessVersionStatus.DEPLOYED) {
            throw new ProcessVersionDeployException(ProcessVersionDeployException.Code.ILLEGAL_STATUS);
        }

        BpmnValidationResult validation = articleCycleBpmnValidator.validate(bpmnXml);
        if (validation.hasErrors()) {
            throw new ProcessVersionDeployException(ProcessVersionDeployException.Code.VALIDATION_ERRORS);
        }

        String deploymentName = ArticleCycleProcess.deploymentNameForSha256(sha256);
        byte[] bpmnBytes = ArticleCycleDeployment.bpmnUtf8Bytes(bpmnXml);

        List<EditorialOffice> activeOffices = dataManager.load(EditorialOffice.class)
                .query("select o from editlab_EditorialOffice o where o.status = :status")
                .parameter("status", EditorialOfficeStatus.ACTIVE.getId())
                .list();

        boolean noActiveOffices = activeOffices.isEmpty();
        List<ProcessVersionDeployResult.OfficeDeployOutcome> outcomes = new ArrayList<>();
        for (EditorialOffice office : activeOffices) {
            outcomes.add(deployToOffice(office, deploymentName, bpmnBytes));
        }

        boolean anyFailed = outcomes.stream()
                .anyMatch(o -> o.outcome() == ProcessVersionDeployResult.OfficeDeployStatus.FAILED);
        if (anyFailed) {
            return new ProcessVersionDeployResult(
                    versionId,
                    version.getVersionNo(),
                    deploymentName,
                    outcomes,
                    false,
                    noActiveOffices);
        }

        persistSuccessfulDeploy(version);
        processDeployer.forgetDeployments();

        return new ProcessVersionDeployResult(
                versionId,
                version.getVersionNo(),
                deploymentName,
                outcomes,
                true,
                noActiveOffices);
    }

    private ProcessVersionDeployResult.OfficeDeployOutcome deployToOffice(EditorialOffice office,
                                                                          String deploymentName,
                                                                          byte[] bpmnBytes) {
        UUID officeId = office.getId();
        String officeLabel = office.getName() != null ? office.getName() : officeId.toString();
        try {
            ArticleCycleDeployment.Result result = ArticleCycleDeployment.deployIfAbsent(
                    engineClient, officeId, deploymentName, bpmnBytes);
            ProcessVersionDeployResult.OfficeDeployStatus status = switch (result.outcome()) {
                case DEPLOYED -> ProcessVersionDeployResult.OfficeDeployStatus.DEPLOYED;
                case ALREADY_PRESENT -> ProcessVersionDeployResult.OfficeDeployStatus.ALREADY_PRESENT;
            };
            return new ProcessVersionDeployResult.OfficeDeployOutcome(officeId, officeLabel, status, null);
        } catch (EngineException exception) {
            String message = officeLabel + ": " + exception.getMessage();
            return new ProcessVersionDeployResult.OfficeDeployOutcome(
                    officeId,
                    officeLabel,
                    ProcessVersionDeployResult.OfficeDeployStatus.FAILED,
                    message);
        }
    }

    private void persistSuccessfulDeploy(ProcessVersion version) {
        ProcessDefinition definition = version.getDefinition();
        OffsetDateTime now = OffsetDateTime.now();
        User deployer = resolveDeployer();

        version.setStatus(ProcessVersionStatus.DEPLOYED);
        version.setDeployedAt(now);
        version.setDeployedBy(deployer);

        SaveContext saveContext = new SaveContext().saving(version);

        ProcessVersion previous = definition.getDeployedVersion();
        if (previous != null && !Objects.equals(previous.getId(), version.getId())) {
            if (previous.getStatus() == ProcessVersionStatus.DEPLOYED) {
                previous.setStatus(ProcessVersionStatus.RETIRED);
                saveContext.saving(previous);
            }
        }

        definition.setDeployedVersion(version);
        saveContext.saving(definition);

        dataManager.save(saveContext);
    }

    private User resolveDeployer() {
        return currentUserService.findUserId()
                .flatMap(userId -> dataManager.load(User.class).id(userId).optional())
                .orElse(null);
    }
}
