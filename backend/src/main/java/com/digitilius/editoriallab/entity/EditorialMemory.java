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

@JmixEntity
@Table(name = "EDITLAB_EDITORIAL_MEMORY", indexes = {
        @Index(name = "IDX_EDITLAB_EDITORIAL_MEMORY_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_EDITORIAL_MEMORY_FINGERPRINT", columnList = "FINGERPRINT"),
        @Index(name = "IDX_EDITLAB_EDITORIAL_MEMORY_SOURCE_FINDING", columnList = "SOURCE_FINDING_ID"),
        @Index(name = "IDX_EDITLAB_EDITORIAL_MEMORY_LOOKUP", columnList = "OFFICE_ID, FINGERPRINT, CHECK_TYPE")
})
@Entity(name = "editlab_EditorialMemory")
public class EditorialMemory extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "FINGERPRINT", nullable = false, length = 255)
    private String fingerprint;

    @NotNull
    @Column(name = "CHECK_TYPE", nullable = false, length = 50)
    private String checkType;

    @NotNull
    @Column(name = "SCOPE", nullable = false, length = 50)
    private String scope;

    @NotNull
    @Column(name = "DECISION", nullable = false, length = 50)
    private String decision = MemoryDecision.DO_NOT_SHOW.getId();

    /**
     * Membership that created the memory row. Named {@code createdByMembership} because {@link BasicEntity}
     * already defines audit {@code createdBy} ({@code String} username).
     */
    @NotNull
    @JoinColumn(name = "CREATED_BY_MEMBERSHIP_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership createdByMembership;

    @JoinColumn(name = "SOURCE_FINDING_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Finding sourceFinding;

    @Lob
    @Column(name = "QUOTE")
    private String quote;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    @InstanceName
    public String getFingerprint() {
        return fingerprint;
    }

    public void setFingerprint(String fingerprint) {
        this.fingerprint = fingerprint;
    }

    public CheckType getCheckType() {
        return checkType == null ? null : CheckType.fromId(checkType);
    }

    public void setCheckType(CheckType checkType) {
        this.checkType = checkType == null ? null : checkType.getId();
    }

    public MemoryScope getScope() {
        return scope == null ? null : MemoryScope.fromId(scope);
    }

    public void setScope(MemoryScope scope) {
        this.scope = scope == null ? null : scope.getId();
    }

    public MemoryDecision getDecision() {
        return decision == null ? null : MemoryDecision.fromId(decision);
    }

    public void setDecision(MemoryDecision decision) {
        this.decision = decision == null ? null : decision.getId();
    }

    public Membership getCreatedByMembership() {
        return createdByMembership;
    }

    public void setCreatedByMembership(Membership createdByMembership) {
        this.createdByMembership = createdByMembership;
    }

    public Finding getSourceFinding() {
        return sourceFinding;
    }

    public void setSourceFinding(Finding sourceFinding) {
        this.sourceFinding = sourceFinding;
    }

    public String getQuote() {
        return quote;
    }

    public void setQuote(String quote) {
        this.quote = quote;
    }
}