// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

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
import java.time.OffsetDateTime;

/** Editor decision on a glossary dictionary entry (direct REST or BPMN glossaryTermApproval). */
@JmixEntity
@Table(name = "EDITLAB_GLOSSARY_DECISION", indexes = {
        @Index(name = "IDX_EDITLAB_GLOSSARY_DECISION_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_GLOSSARY_DECISION_ENTRY", columnList = "ENTRY_ID"),
        @Index(name = "IDX_EDITLAB_GLOSSARY_DECISION_ARTICLE", columnList = "ARTICLE_ID")
})
@Entity(name = "editlab_GlossaryDecision")
public class GlossaryDecision extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @JoinColumn(name = "ENTRY_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private DictionaryEntry entry;

    @JoinColumn(name = "ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article article;

    @NotNull
    @Column(name = "DECISION_", nullable = false, length = 50)
    private String decision;

    @Lob
    @Column(name = "RATIONALE")
    private String rationale;

    @JoinColumn(name = "DECIDED_BY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership decidedBy;

    @InstanceName
    @NotNull
    @Column(name = "DECIDED_AT", nullable = false)
    private OffsetDateTime decidedAt;

    @Column(name = "SOURCE_TASK_ID", length = 64)
    private String sourceTaskId;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public DictionaryEntry getEntry() {
        return entry;
    }

    public void setEntry(DictionaryEntry entry) {
        this.entry = entry;
    }

    public Article getArticle() {
        return article;
    }

    public void setArticle(Article article) {
        this.article = article;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getRationale() {
        return rationale;
    }

    public void setRationale(String rationale) {
        this.rationale = rationale;
    }

    public Membership getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(Membership decidedBy) {
        this.decidedBy = decidedBy;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(OffsetDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getSourceTaskId() {
        return sourceTaskId;
    }

    public void setSourceTaskId(String sourceTaskId) {
        this.sourceTaskId = sourceTaskId;
    }
}