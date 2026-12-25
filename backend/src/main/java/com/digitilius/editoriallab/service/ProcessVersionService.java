// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.BpmnLineDiff;
import com.digitilius.editoriallab.process.validation.BpmnValidationResult;
import com.digitilius.editoriallab.process.validation.ProcessBpmnValidatorRegistry;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service("editlab_ProcessVersionService")
public class ProcessVersionService {

    private static final String IDX_VERSION_DEFINITION_NUMBER =
            "IDX_UNQ_EDITLAB_PROCESS_VERSION_DEFINITION_NUMBER";

    private final DataManager dataManager;
    private final ProcessBpmnValidatorRegistry bpmnValidatorRegistry;

    public ProcessVersionService(DataManager dataManager, ProcessBpmnValidatorRegistry bpmnValidatorRegistry) {
        this.dataManager = dataManager;
        this.bpmnValidatorRegistry = bpmnValidatorRegistry;
    }

    public List<ProcessDefinition> listDefinitions() {
        return dataManager.load(ProcessDefinition.class)
                .query("select d from editlab_ProcessDefinition d order by d.key")
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("deployedVersion", FetchPlan.BASE))
                .list();
    }

    public List<ProcessVersion> listVersions(UUID definitionId) {
        return dataManager.load(ProcessVersion.class)
                .query("select pv from editlab_ProcessVersion pv "
                        + "where pv.definition.id = :definitionId order by pv.versionNo desc")
                .parameter("definitionId", definitionId)
                .fetchPlan(FetchPlan.BASE)
                .list();
    }

    public String loadBpmnXml(UUID versionId) {
        return loadVersion(versionId).getBpmnXml();
    }

    public ProcessVersion saveNewVersion(UUID definitionId, String bpmnXml, @Nullable String comment) {
        if (bpmnXml == null || bpmnXml.isBlank()) {
            throw new ProcessVersionException(ProcessVersionException.Code.BLANK_XML);
        }

        ProcessDefinition definition = dataManager.load(ProcessDefinition.class)
                .id(definitionId)
                .optional()
                .orElseThrow(() -> new ProcessVersionException(ProcessVersionException.Code.DEFINITION_NOT_FOUND));

        BpmnValidationResult validation = bpmnValidatorRegistry.validate(definition.getKey(), bpmnXml);
        String sha256 = sha256Hex(bpmnXml);
        String trimmedComment = comment != null && !comment.isBlank() ? comment.trim() : null;

        return insertVersion(definition, bpmnXml, sha256, validation, trimmedComment, false);
    }

    public String diffWithPrevious(UUID versionId) {
        ProcessVersion version = loadVersion(versionId);
        if (version.getVersionNo() == 1) {
            return diffWithClasspathSeed(version.getBpmnXml());
        }
        ProcessVersion previous = loadVersionByNumber(version.getDefinition().getId(), version.getVersionNo() - 1);
        return BpmnLineDiff.unified(previous.getBpmnXml(), version.getBpmnXml());
    }

    public String diffWithClasspathSeed(String targetXml) {
        return BpmnLineDiff.unified(loadClasspathSeedXml(), targetXml);
    }

    private ProcessVersion insertVersion(ProcessDefinition definition,
                                         String bpmnXml,
                                         String sha256,
                                         BpmnValidationResult validation,
                                         @Nullable String comment,
                                         boolean isRetry) {
        int versionNo = nextVersionNumber(definition.getId());
        OffsetDateTime now = OffsetDateTime.now();

        ProcessVersion version = dataManager.create(ProcessVersion.class);
        version.setDefinition(definition);
        version.setVersionNo(versionNo);
        version.setBpmnXml(bpmnXml);
        version.setSha256(sha256);
        version.setComment(comment);
        version.setValidationResult(validation.toJson());

        if (validation.hasErrors()) {
            version.setStatus(ProcessVersionStatus.DRAFT);
            version.setValidatedAt(null);
        } else {
            version.setStatus(ProcessVersionStatus.VALIDATED);
            version.setValidatedAt(now);
        }

        try {
            return dataManager.save(version);
        } catch (RuntimeException exception) {
            if (!isRetry && isUniqueViolation(exception, IDX_VERSION_DEFINITION_NUMBER)) {
                return insertVersion(definition, bpmnXml, sha256, validation, comment, true);
            }
            if (isRetry && isUniqueViolation(exception, IDX_VERSION_DEFINITION_NUMBER)) {
                throw new ProcessVersionException(ProcessVersionException.Code.CONCURRENT_VERSION);
            }
            throw exception;
        }
    }

    private ProcessVersion loadVersion(UUID versionId) {
        return dataManager.load(ProcessVersion.class)
                .id(versionId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("definition", FetchPlan.BASE))
                .optional()
                .orElseThrow(() -> new ProcessVersionException(ProcessVersionException.Code.VERSION_NOT_FOUND));
    }

    private ProcessVersion loadVersionByNumber(UUID definitionId, int versionNo) {
        return dataManager.load(ProcessVersion.class)
                .query("select pv from editlab_ProcessVersion pv "
                        + "where pv.definition.id = :definitionId and pv.versionNo = :versionNo")
                .parameter("definitionId", definitionId)
                .parameter("versionNo", versionNo)
                .optional()
                .orElseThrow(() -> new ProcessVersionException(ProcessVersionException.Code.VERSION_NOT_FOUND));
    }

    private int nextVersionNumber(UUID definitionId) {
        Integer max = dataManager.loadValue(
                        "select max(pv.versionNo) from editlab_ProcessVersion pv "
                                + "where pv.definition.id = :definitionId",
                        Integer.class)
                .parameter("definitionId", definitionId)
                .optional()
                .orElse(null);
        return max == null ? 1 : max + 1;
    }

    private static String loadClasspathSeedXml() {
        try {
            return new ClassPathResource(ArticleCycleProcess.RESOURCE)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String sha256Hex(String utf8Xml) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(utf8Xml.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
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
