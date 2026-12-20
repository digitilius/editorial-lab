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
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_PROMPT", indexes = {
        @Index(name = "IDX_EDITLAB_PROMPT_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_UNQ_EDITLAB_PROMPT_OFFICE_CODE", columnList = "OFFICE_ID, CODE", unique = true)
})
@Entity(name = "editlab_Prompt")
public class Prompt extends BasicEntity {

    @NotNull
    @Column(name = "CODE", nullable = false, length = 128)
    private String code;

    @NotNull
    @Column(name = "PURPOSE", nullable = false, length = 50)
    private String purpose;

    @JoinColumn(name = "OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice office;

    @Column(name = "CHECK_TYPE", length = 50)
    private String checkType;

    @Lob
    @Column(name = "DESCRIPTION")
    private String description;

    @InstanceName
    @DependsOnProperties({"code", "office"})
    public String getDisplayName() {
        return code;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public PromptPurpose getPurpose() {
        return purpose == null ? null : PromptPurpose.fromId(purpose);
    }

    public void setPurpose(PromptPurpose purpose) {
        this.purpose = purpose == null ? null : purpose.getId();
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public CheckType getCheckType() {
        return checkType == null ? null : CheckType.fromId(checkType);
    }

    public void setCheckType(CheckType checkType) {
        this.checkType = checkType == null ? null : checkType.getId();
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}