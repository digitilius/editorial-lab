// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.service.OfficeProcessService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deploys configured BPMN processes into the engine, one deployment per office (tenant) and process key.
 */
@Component
public class ProcessDeployer {

    private static final Logger log = LoggerFactory.getLogger(ProcessDeployer.class);

    private record OfficeProcessDeployKey(UUID officeId, String processKey) {
    }

    private record DeployTarget(String deploymentName, String resourceFileName, byte[] bpmn) {
    }

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final OfficeProcessService officeProcessService;
    private final byte[] classpathMvpBpmn;
    private final String classpathMvpDeploymentName;
    private final Map<OfficeProcessDeployKey, String> ensuredDeploymentByOfficeKey = new ConcurrentHashMap<>();

    public ProcessDeployer(EngineClient engineClient,
                           EngineProperties properties,
                           DataManager dataManager,
                           SystemAuthenticator systemAuthenticator,
                           OfficeProcessService officeProcessService) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.officeProcessService = officeProcessService;
        this.classpathMvpBpmn = readClasspathBpmn();
        this.classpathMvpDeploymentName = deploymentNameForClasspath(classpathMvpBpmn);
    }

    /** Deployment name for the MVP article cycle (backward compatible). */
    public String deploymentName() {
        DeployTarget target = resolveTarget(ArticleCycleProcess.PROCESS_KEY);
        return target != null ? target.deploymentName() : classpathMvpDeploymentName;
    }

    public String deploymentName(String processKey) {
        DeployTarget target = resolveTarget(processKey);
        if (target == null) {
            return null;
        }
        return target.deploymentName();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void deployAllOffices() {
        if (!properties.isEnabled()) {
            log.info("Engine integration is disabled; process definitions are not deployed");
            return;
        }
        List<UUID> officeIds = systemAuthenticator.withSystem(() -> dataManager.load(EditorialOffice.class)
                .all()
                .list()
                .stream()
                .map(EditorialOffice::getId)
                .toList());
        for (UUID officeId : officeIds) {
            try {
                ensureDeployed(officeId);
            } catch (EngineException e) {
                log.warn("Process definition not deployed for office {}: {}", officeId, e.getMessage());
            }
        }
    }

    public void ensureDeployed(UUID officeId) {
        if (!properties.isEnabled()) {
            return;
        }
        Set<String> processKeys = systemAuthenticator.withSystem(
                () -> officeProcessService.findDistinctActiveProcessKeys(officeId));
        // Article start still uses mvpArticleCycle, so it is deployed for every office.
        ensureProcessDeployed(officeId, ArticleCycleProcess.PROCESS_KEY);
        for (String processKey : processKeys) {
            if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
                continue;
            }
            ensureProcessDeployed(officeId, processKey);
        }
    }

    private void ensureProcessDeployed(UUID officeId, String processKey) {
        DeployTarget target = resolveTarget(processKey);
        if (target == null) {
            log.debug("Skipping deploy for office {} process {}: no BPMN target", officeId, processKey);
            return;
        }
        OfficeProcessDeployKey cacheKey = new OfficeProcessDeployKey(officeId, processKey);
        String cachedName = ensuredDeploymentByOfficeKey.get(cacheKey);
        if (target.deploymentName().equals(cachedName)) {
            return;
        }
        ArticleCycleDeployment.Result result = ArticleCycleDeployment.deployIfAbsent(
                engineClient,
                officeId,
                target.deploymentName(),
                target.resourceFileName(),
                target.bpmn());
        if (result.outcome() == ArticleCycleDeployment.Outcome.DEPLOYED) {
            log.info("Deployed {} for office {} ({})", target.deploymentName(), officeId, processKey);
        }
        ensuredDeploymentByOfficeKey.put(cacheKey, target.deploymentName());
    }

    public void forgetDeployments() {
        ensuredDeploymentByOfficeKey.clear();
    }

    @Nullable
    private DeployTarget resolveTarget(String processKey) {
        return systemAuthenticator.withSystem(() -> {
            try {
                ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                        .query("select d from editlab_ProcessDefinition d where d.key = :key")
                        .parameter("key", processKey)
                        .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                                .add("deployedVersion", dv -> dv.add("bpmnXml").add("sha256")))
                        .optional()
                        .orElse(null);

                if (definition != null && definition.getDeployedVersion() != null) {
                    ProcessVersion deployed = definition.getDeployedVersion();
                    String bpmnXml = deployed.getBpmnXml();
                    String sha256 = deployed.getSha256();
                    if (bpmnXml != null && !bpmnXml.isBlank() && sha256 != null && !sha256.isBlank()) {
                        String name = ProcessDeploymentNames.deploymentNameForSha256(processKey, sha256);
                        return new DeployTarget(
                                name,
                                ProcessDeploymentNames.resourceFileName(processKey),
                                ArticleCycleDeployment.bpmnUtf8Bytes(bpmnXml));
                    }
                    log.error(
                            "Process definition {} points at missing or incomplete deployed version {}",
                            processKey,
                            deployed.getId());
                }

                if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
                    return new DeployTarget(
                            classpathMvpDeploymentName,
                            ArticleCycleProcess.RESOURCE_NAME,
                            classpathMvpBpmn);
                }
                return null;
            } catch (RuntimeException exception) {
                log.warn("Cannot load process deployment target for {}: {}", processKey, exception.getMessage());
                return null;
            }
        });
    }

    private static byte[] readClasspathBpmn() {
        try (InputStream in = new ClassPathResource(ArticleCycleProcess.RESOURCE).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + ArticleCycleProcess.RESOURCE, e);
        }
    }

    private static String deploymentNameForClasspath(byte[] bpmn) {
        return ArticleCycleProcess.DEPLOYMENT_PREFIX
                + HexFormat.of().formatHex(sha256(bpmn)).substring(0, 12);
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}