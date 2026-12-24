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
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_DICTIONARY_ENTRY", indexes = {
        @Index(name = "IDX_EDITLAB_DICTIONARY_ENTRY_DICTIONARY", columnList = "DICTIONARY_ID"),
        @Index(name = "IDX_EDITLAB_DICTIONARY_ENTRY_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_DictionaryEntry")
public class DictionaryEntry extends BasicEntity {

    @JoinColumn(name = "OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice office;

    @NotNull
    @JoinColumn(name = "DICTIONARY_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Dictionary dictionary;

    @InstanceName
    @NotNull
    @Column(name = "TERM", nullable = false, length = 255)
    private String term;

    @Lob
    @Column(name = "VARIANTS")
    private String variants;

    @Column(name = "PREFERRED", length = 255)
    private String preferred;

    @Lob
    @Column(name = "RULE")
    private String rule;

    @Lob
    @Column(name = "COMMENT_TEXT")
    private String comment;

    @Column(name = "SEVERITY")
    private Integer severity;

    @Column(name = "STATUS", length = 50)
    private String status;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public Dictionary getDictionary() {
        return dictionary;
    }

    public void setDictionary(Dictionary dictionary) {
        this.dictionary = dictionary;
    }

    public String getTerm() {
        return term;
    }

    public void setTerm(String term) {
        this.term = term;
    }

    public String getVariants() {
        return variants;
    }

    public void setVariants(String variants) {
        this.variants = variants;
    }

    public String getPreferred() {
        return preferred;
    }

    public void setPreferred(String preferred) {
        this.preferred = preferred;
    }

    public String getRule() {
        return rule;
    }

    public void setRule(String rule) {
        this.rule = rule;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public FindingSeverity getSeverity() {
        return severity == null ? null : FindingSeverity.fromId(severity);
    }

    public void setSeverity(FindingSeverity severity) {
        this.severity = severity == null ? null : severity.getId();
    }

    public DictionaryEntryStatus getStatus() {
        return status == null ? DictionaryEntryStatus.APPROVED : DictionaryEntryStatus.fromId(status);
    }

    public void setStatus(DictionaryEntryStatus status) {
        this.status = status == null ? DictionaryEntryStatus.APPROVED.getId() : status.getId();
    }

    @PrePersist
    @PreUpdate
    private void ensureStatusBeforePersist() {
        if (status == null) {
            status = DictionaryEntryStatus.APPROVED.getId();
        }
    }
}
