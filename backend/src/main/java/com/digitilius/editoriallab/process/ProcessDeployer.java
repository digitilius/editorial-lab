// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deploys the article-cycle BPMN into the engine, one deployment per office (tenant).
 *
 * <p>The deployment name carries a short hash of the BPMN content, so a deployment is idempotent: the
 * deployer first looks for a deployment of the tenant with that name and deploys only when there is
 * none. A changed BPMN gets a new name and becomes a new version of the process definition. All offices
 * are deployed when the application is ready; an office created later is deployed on its first process
 * start. A failure is logged and retried on the next call.
 */
@Component
public class ProcessDeployer {

    private static final Logger log = LoggerFactory.getLogger(ProcessDeployer.class);

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final byte[] classpathBpmn;
    private final String classpathDeploymentName;
    private final Map<UUID, String> ensuredDeploymentByOffice = new ConcurrentHashMap<>();

    public ProcessDeployer(EngineClient engineClient,
                           EngineProperties properties,
                           DataManager dataManager,
                           SystemAuthenticator systemAuthenticator) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.classpathBpmn = readClasspathBpmn();
        this.classpathDeploymentName = deploymentNameForClasspath(classpathBpmn);
    }

    private record DeployTarget(String deploymentName, byte[] bpmn) {
    }

    /** Name of the deployment that holds the current BPMN (DB pointer when set, else classpath). */
    public String deploymentName() {
        DeployTarget target = resolveTarget();
        return target != null ? target.deploymentName() : classpathDeploymentName;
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

    /**
     * Makes sure the current BPMN is deployed for the office.
     *
     * @throws EngineException when the engine cannot be asked or refuses the deployment
     */
    public void ensureDeployed(UUID officeId) {
        if (!properties.isEnabled()) {
            return;
        }
        DeployTarget target = resolveTarget();
        if (target == null) {
            log.warn("Skipping process deploy for office {}: could not resolve deployment target", officeId);
            return;
        }
        String cachedName = ensuredDeploymentByOffice.get(officeId);
        if (target.deploymentName().equals(cachedName)) {
            return;
        }
        ArticleCycleDeployment.Result result = ArticleCycleDeployment.deployIfAbsent(
                engineClient, officeId, target.deploymentName(), target.bpmn());
        if (result.outcome() == ArticleCycleDeployment.Outcome.DEPLOYED) {
            log.info("Deployed {} for office {}", target.deploymentName(), officeId);
        }
        ensuredDeploymentByOffice.put(officeId, target.deploymentName());
    }

    /** Forgets which offices are deployed, so the next call asks the engine again. */
    public void forgetDeployments() {
        ensuredDeploymentByOffice.clear();
    }

    @Nullable
    private DeployTarget resolveTarget() {
        return systemAuthenticator.withSystem(() -> {
            try {
                ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                        .query("select d from editlab_ProcessDefinition d where d.key = :key")
                        .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                        .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                                .add("deployedVersion", dv -> dv.add("bpmnXml").add("sha256")))
                        .optional()
                        .orElse(null);

                if (definition == null || definition.getDeployedVersion() == null) {
                    return new DeployTarget(classpathDeploymentName, classpathBpmn);
                }

                ProcessVersion deployed = definition.getDeployedVersion();
                String bpmnXml = deployed.getBpmnXml();
                String sha256 = deployed.getSha256();
                if (bpmnXml == null || bpmnXml.isBlank() || sha256 == null || sha256.isBlank()) {
                    log.error("Process definition {} points at missing or incomplete deployed version {}",
                            ArticleCycleProcess.PROCESS_KEY, deployed.getId());
                    return null;
                }
                String name = ArticleCycleProcess.deploymentNameForSha256(sha256);
                return new DeployTarget(name, ArticleCycleDeployment.bpmnUtf8Bytes(bpmnXml));
            } catch (RuntimeException exception) {
                log.warn("Cannot load process deployment target from database: {}", exception.getMessage());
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
        return ArticleCycleProcess.DEPLOYMENT_PREFIX + HexFormat.of().formatHex(sha256(bpmn)).substring(0, 12);
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
