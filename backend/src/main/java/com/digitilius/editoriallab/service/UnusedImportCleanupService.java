// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.files.ContentStorage;
import io.jmix.core.DataManager;
import io.jmix.core.FileRef;
import io.jmix.core.security.SystemAuthenticator;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Removes unused imports older than {@link UnusedImportCleanupProperties#getUnusedRetention()} and their
 * staged files in {@link ContentStorage}.
 */
@Service("editlab_UnusedImportCleanupService")
public class UnusedImportCleanupService {

    private static final Logger log = LoggerFactory.getLogger(UnusedImportCleanupService.class);

    private final UnusedImportCleanupProperties properties;
    private final DataManager dataManager;
    private final ContentStorage contentStorage;
    private final SystemAuthenticator systemAuthenticator;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNew;

    public UnusedImportCleanupService(UnusedImportCleanupProperties properties,
                                      DataManager dataManager,
                                      ContentStorage contentStorage,
                                      SystemAuthenticator systemAuthenticator,
                                      ObjectMapper objectMapper,
                                      PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.dataManager = dataManager;
        this.contentStorage = contentStorage;
        this.systemAuthenticator = systemAuthenticator;
        this.objectMapper = objectMapper;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Finds candidate imports and purges them one at a time. Failures on one import do not stop the rest.
     */
    public UnusedImportCleanupResult runOnce() {
        return systemAuthenticator.withSystem(this::runOnceAsSystem);
    }

    private UnusedImportCleanupResult runOnceAsSystem() {
        OffsetDateTime cutoff = OffsetDateTime.now().minus(properties.getUnusedRetention());
        List<Import> candidates = dataManager.load(Import.class)
                .query("select i from editlab_Import i where i.article is null and i.createdDate < :cutoff")
                .parameter("cutoff", cutoff)
                .list();

        int importsRemoved = 0;
        int filesRemoved = 0;
        int failures = 0;
        for (Import candidate : candidates) {
            UUID importId = candidate.getId();
            try {
                PurgeCounts counts = requiresNew.execute(status -> purgeOne(importId));
                importsRemoved += counts.importsRemoved();
                filesRemoved += counts.filesRemoved();
            } catch (RuntimeException exception) {
                log.warn("Unused import cleanup failed for import {}", importId, exception);
                failures++;
            }
        }
        log.info(
                "Unused import cleanup: removed {} imports, {} files, {} failures",
                importsRemoved,
                filesRemoved,
                failures);
        return new UnusedImportCleanupResult(importsRemoved, filesRemoved, failures);
    }

    private PurgeCounts purgeOne(UUID importId) {
        Import importRow = dataManager.load(Import.class).id(importId).one();
        if (importRow.getArticle() != null) {
            return new PurgeCounts(0, 0);
        }
        int filesRemoved = 0;
        FileRef sourceFile = importRow.getFile();
        if (sourceFile != null) {
            contentStorage.delete(sourceFile);
            filesRemoved++;
        }
        for (JsonNode staged : readStagedMedia(importRow.getStagedMedia())) {
            JsonNode fileNode = staged.get("file");
            if (fileNode == null || fileNode.isNull()) {
                continue;
            }
            contentStorage.delete(FileRef.fromString(fileNode.asString()));
            filesRemoved++;
        }
        dataManager.remove(importRow);
        return new PurgeCounts(1, filesRemoved);
    }

    private JsonNode readStagedMedia(String stagedMediaJson) {
        if (stagedMediaJson == null) {
            return objectMapper.createArrayNode();
        }
        JsonNode node = objectMapper.readTree(stagedMediaJson);
        return node.isArray() ? node : objectMapper.createArrayNode();
    }

    private record PurgeCounts(int importsRemoved, int filesRemoved) {
    }
}