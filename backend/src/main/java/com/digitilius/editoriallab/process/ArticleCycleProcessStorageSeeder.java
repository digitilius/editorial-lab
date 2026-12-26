// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent startup seeder for the article-cycle process definition and deployed v1 in storage.
 * Runs on every application ready event, independent of {@code editorial.seed.enabled}.
 */
@Component("editlab_ArticleCycleProcessStorageSeeder")
public class ArticleCycleProcessStorageSeeder {

    private static final Logger log = LoggerFactory.getLogger(ArticleCycleProcessStorageSeeder.class);

    static final String MVP_DEFINITION_NAME = "Цикл материала MVP";
    private static final String DIGEST_DEFINITION_NAME = "Цикл дайджеста";
    private static final String TRANSLATION_DEFINITION_NAME = "Цикл перевода";
    private static final String GLOSSARY_DEFINITION_NAME = "Согласование термина";

    private static final String IDX_DEFINITION_KEY = "IDX_UNQ_EDITLAB_PROCESS_DEFINITION_KEY";
    private static final String IDX_VERSION_DEFINITION_NUMBER =
            "IDX_UNQ_EDITLAB_PROCESS_VERSION_DEFINITION_NUMBER";

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public ArticleCycleProcessStorageSeeder(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            systemAuthenticator.withSystem(() -> {
                ensureSeeded();
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Article-cycle process storage seed failed: {}", e.getMessage());
        }
    }

    /** Ensures the MVP article-cycle definition exists with a single deployed v1 when the database has no versions. */
    public void ensureSeeded() {
        ProcessDefinition definition = findOrCreateDefinition();
        ensureFirstVersion(definition);
        repairDeployedPointer(definition.getId());
        ProcessDefinition digestDefinition = ensureDefinitionOnly(DigestCycleProcess.PROCESS_KEY, DIGEST_DEFINITION_NAME);
        if (digestDefinition != null) {
            ensureFirstVersion(digestDefinition, DigestCycleProcess.PROCESS_KEY, DigestCycleProcess.RESOURCE);
            repairDeployedPointer(digestDefinition.getId(), DigestCycleProcess.PROCESS_KEY);
        }
        ProcessDefinition translationDefinition =
                ensureDefinitionOnly(TranslationCycleProcess.PROCESS_KEY, TRANSLATION_DEFINITION_NAME);
        if (translationDefinition != null) {
            ensureFirstVersion(translationDefinition, TranslationCycleProcess.PROCESS_KEY, TranslationCycleProcess.RESOURCE);
            repairDeployedPointer(translationDefinition.getId(), TranslationCycleProcess.PROCESS_KEY);
        }
        ProcessDefinition glossaryDefinition =
                ensureDefinitionOnly(GlossaryTermApprovalProcess.PROCESS_KEY, GLOSSARY_DEFINITION_NAME);
        if (glossaryDefinition != null) {
            ensureFirstVersion(
                    glossaryDefinition, GlossaryTermApprovalProcess.PROCESS_KEY, GlossaryTermApprovalProcess.RESOURCE);
            repairDeployedPointer(glossaryDefinition.getId(), GlossaryTermApprovalProcess.PROCESS_KEY);
        }
    }

    static byte[] loadClasspathBpmnBytes() {
        return loadClasspathBpmnBytes(ArticleCycleProcess.RESOURCE);
    }

    static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private ProcessDefinition ensureDefinitionOnly(String key, String name) {
        ProcessDefinition existing = findDefinitionByKey(key);
        if (existing != null) {
            return existing;
        }
        ProcessDefinition created = dataManager.create(ProcessDefinition.class);
        created.setKey(key);
        created.setName(name);
        try {
            ProcessDefinition saved = dataManager.save(created);
            log.info("Created process definition {}", key);
            return saved;
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_DEFINITION_KEY)) {
                log.debug("Concurrent create of process definition {}; ignoring", key);
                return findDefinitionByKey(key);
            }
            throw e;
        }
    }

    private ProcessDefinition findOrCreateDefinition() {
        ProcessDefinition existing = findDefinitionByKey(ArticleCycleProcess.PROCESS_KEY);
        if (existing != null) {
            log.debug("Process definition {} already exists", ArticleCycleProcess.PROCESS_KEY);
            return existing;
        }
        ProcessDefinition created = dataManager.create(ProcessDefinition.class);
        created.setKey(ArticleCycleProcess.PROCESS_KEY);
        created.setName(MVP_DEFINITION_NAME);
        try {
            ProcessDefinition saved = dataManager.save(created);
            log.info("Created process definition {}", ArticleCycleProcess.PROCESS_KEY);
            return saved;
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_DEFINITION_KEY)) {
                log.debug("Concurrent create of process definition {}; reloading", ArticleCycleProcess.PROCESS_KEY);
                ProcessDefinition reloaded = findDefinitionByKey(ArticleCycleProcess.PROCESS_KEY);
                if (reloaded == null) {
                    throw new IllegalStateException(
                            "Process definition " + ArticleCycleProcess.PROCESS_KEY
                                    + " missing after unique constraint race", e);
                }
                return reloaded;
            }
            throw e;
        }
    }

    private void ensureFirstVersion(ProcessDefinition definition) {
        ensureFirstVersion(definition, ArticleCycleProcess.PROCESS_KEY, ArticleCycleProcess.RESOURCE);
    }

    private void ensureFirstVersion(ProcessDefinition definition, String processKey, String resourcePath) {
        long versionCount = dataManager.loadValue(
                        "select count(pv) from editlab_ProcessVersion pv where pv.definition.id = :definitionId",
                        Long.class)
                .parameter("definitionId", definition.getId())
                .one();
        if (versionCount > 0) {
            log.debug("Process definition {} already has versions; seeder will not add one", processKey);
            return;
        }
        byte[] bytes = loadClasspathBpmnBytes(resourcePath);
        String bpmnXml = new String(bytes, StandardCharsets.UTF_8);
        String sha256 = sha256Hex(bytes);

        ProcessVersion version = dataManager.create(ProcessVersion.class);
        version.setDefinition(definition);
        version.setVersionNo(1);
        version.setBpmnXml(bpmnXml);
        version.setSha256(sha256);
        version.setStatus(ProcessVersionStatus.DEPLOYED);
        version.setDeployedAt(OffsetDateTime.now());
        version.setDeployedBy(null);
        try {
            dataManager.save(version);
            log.info("Created deployed v1 for process definition {}", processKey);
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_VERSION_DEFINITION_NUMBER)) {
                log.debug("Concurrent create of v1 for process definition {}; ignoring", processKey);
                return;
            }
            throw e;
        }
    }

    static byte[] loadClasspathBpmnBytes(String resourcePath) {
        try (InputStream in = new ClassPathResource(resourcePath).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + resourcePath, e);
        }
    }

    private void repairDeployedPointer(UUID definitionId) {
        repairDeployedPointer(definitionId, ArticleCycleProcess.PROCESS_KEY);
    }

    private void repairDeployedPointer(UUID definitionId, String processKey) {
        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .id(definitionId)
                .one();
        if (definition.getDeployedVersion() != null) {
            return;
        }
        List<ProcessVersion> versions = dataManager.load(ProcessVersion.class)
                .query("select pv from editlab_ProcessVersion pv where pv.definition.id = :definitionId")
                .parameter("definitionId", definitionId)
                .list();
        if (versions.size() != 1) {
            return;
        }
        ProcessVersion only = versions.getFirst();
        if (only.getVersionNo() != 1 || only.getStatus() != ProcessVersionStatus.DEPLOYED) {
            return;
        }
        definition.setDeployedVersion(only);
        dataManager.save(definition);
        log.info("Repaired deployed version pointer for process definition {}", processKey);
    }

    private ProcessDefinition findDefinitionByKey(String key) {
        return dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d where d.key = :key")
                .parameter("key", key)
                .optional()
                .orElse(null);
    }

    private static boolean isUniqueViolation(RuntimeException exception, String constraintName) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return constraintName.equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }
}