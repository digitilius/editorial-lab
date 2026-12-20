// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.EditorialOffice;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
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
    private final byte[] bpmn;
    private final String deploymentName;
    private final Set<UUID> deployedOffices = ConcurrentHashMap.newKeySet();

    public ProcessDeployer(EngineClient engineClient,
                           EngineProperties properties,
                           DataManager dataManager,
                           SystemAuthenticator systemAuthenticator) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.bpmn = readBpmn();
        this.deploymentName = ArticleCycleProcess.DEPLOYMENT_PREFIX + HexFormat.of().formatHex(sha256(bpmn)).substring(0, 12);
    }

    /** Name of the deployment that holds the current BPMN. */
    public String deploymentName() {
        return deploymentName;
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
        if (deployedOffices.contains(officeId)) {
            return;
        }
        String tenantId = officeId.toString();
        if (engineClient.findDeployments(tenantId, deploymentName).isEmpty()) {
            EngineDeployment deployment = engineClient.deploy(tenantId, deploymentName, ArticleCycleProcess.RESOURCE_NAME, bpmn);
            log.info("Deployed {} for office {} as deployment {}", deploymentName, officeId, deployment.id());
        }
        deployedOffices.add(officeId);
    }

    /** Forgets which offices are deployed, so the next call asks the engine again. */
    void forgetDeployments() {
        deployedOffices.clear();
    }

    private static byte[] readBpmn() {
        try (InputStream in = new ClassPathResource(ArticleCycleProcess.RESOURCE).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + ArticleCycleProcess.RESOURCE, e);
        }
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
