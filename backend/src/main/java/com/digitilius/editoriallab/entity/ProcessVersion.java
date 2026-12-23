// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.DependsOnProperties;
import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_PROCESS_VERSION", uniqueConstraints = {
        @UniqueConstraint(name = "IDX_UNQ_EDITLAB_PROCESS_VERSION_DEFINITION_NUMBER",
                columnNames = {"DEFINITION_ID", "VERSION_NO"})
}, indexes = {
        @Index(name = "IDX_EDITLAB_PROCESS_VERSION_DEFINITION", columnList = "DEFINITION_ID")
})
@Entity(name = "editlab_ProcessVersion")
public class ProcessVersion extends BasicEntity {

    @NotNull
    @JoinColumn(name = "DEFINITION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private ProcessDefinition definition;

    @NotNull
    @Column(name = "VERSION_NO", nullable = false)
    private Integer versionNo;

    @NotNull
    @Lob
    @Column(name = "BPMN_XML", nullable = false)
    private String bpmnXml;

    @NotNull
    @Column(name = "SHA256", nullable = false, length = 64)
    private String sha256;

    @NotNull
    @Column(name = "STATUS", nullable = false, length = 50)
    private String status = ProcessVersionStatus.DRAFT.getId();

    @Lob
    @Column(name = "COMMENT_")
    private String comment;

    @Column(name = "VALIDATED_AT")
    private OffsetDateTime validatedAt;

    @Lob
    @Column(name = "VALIDATION_RESULT")
    private String validationResult;

    @Column(name = "DEPLOYED_AT")
    private OffsetDateTime deployedAt;

    @JoinColumn(name = "DEPLOYED_BY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private User deployedBy;

    @InstanceName
    @DependsOnProperties({"definition", "versionNo"})
    public String getDisplayName() {
        String definitionKey = definition != null ? definition.getKey() : null;
        return definitionKey != null ? definitionKey + " #" + versionNo : String.valueOf(versionNo);
    }

    public ProcessDefinition getDefinition() {
        return definition;
    }

    public void setDefinition(ProcessDefinition definition) {
        this.definition = definition;
    }

    public Integer getVersionNo() {
        return versionNo;
    }

    public void setVersionNo(Integer versionNo) {
        this.versionNo = versionNo;
    }

    public String getBpmnXml() {
        return bpmnXml;
    }

    public void setBpmnXml(String bpmnXml) {
        this.bpmnXml = bpmnXml;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public ProcessVersionStatus getStatus() {
        return status == null ? null : ProcessVersionStatus.fromId(status);
    }

    public void setStatus(ProcessVersionStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public OffsetDateTime getValidatedAt() {
        return validatedAt;
    }

    public void setValidatedAt(OffsetDateTime validatedAt) {
        this.validatedAt = validatedAt;
    }

    public String getValidationResult() {
        return validationResult;
    }

    public void setValidationResult(String validationResult) {
        this.validationResult = validationResult;
    }

    public OffsetDateTime getDeployedAt() {
        return deployedAt;
    }

    public void setDeployedAt(OffsetDateTime deployedAt) {
        this.deployedAt = deployedAt;
    }

    public User getDeployedBy() {
        return deployedBy;
    }

    public void setDeployedBy(User deployedBy) {
        this.deployedBy = deployedBy;
    }
}