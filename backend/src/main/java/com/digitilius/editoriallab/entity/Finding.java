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

@JmixEntity
@Table(name = "EDITLAB_FINDING", indexes = {
        @Index(name = "IDX_EDITLAB_FINDING_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_FINDING_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_FINDING_RUN", columnList = "RUN_ID"),
        @Index(name = "IDX_EDITLAB_FINDING_DECIDED_BY", columnList = "DECIDED_BY_ID"),
        @Index(name = "IDX_EDITLAB_FINDING_ARTICLE_STATUS", columnList = "ARTICLE_ID, STATUS"),
        @Index(name = "IDX_EDITLAB_FINDING_FINGERPRINT", columnList = "FINGERPRINT")
})
@Entity(name = "editlab_Finding")
public class Finding extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; application services keep {@code office == article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @JoinColumn(name = "RUN_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private CheckRun run;

    @NotNull
    @Column(name = "TYPE", nullable = false, length = 50)
    private String type;

    @NotNull
    @Column(name = "SEVERITY", nullable = false)
    private Integer severity;

    @NotNull
    @Column(name = "TITLE", nullable = false, length = 255)
    private String title;

    @Lob
    @Column(name = "EXPLANATION")
    private String explanation;

    @Lob
    @Column(name = "SUGGESTION")
    private String suggestion;

    @Column(name = "AUTO_FIX")
    private Boolean autoFix = false;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = FindingStatus.OPEN.getId();

    /**
     * Membership that accepted or rejected the finding. Named {@code decidedBy} to avoid confusion with
     * audit fields on {@link BasicEntity}.
     */
    @JoinColumn(name = "DECIDED_BY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership decidedBy;

    @Column(name = "DECIDED_AT")
    private OffsetDateTime decidedAt;

    @Lob
    @Column(name = "DECISION_COMMENT")
    private String decisionComment;

    @Column(name = "FACT_VERDICT")
    private Integer factVerdict;

    @Column(name = "CLAIM_STATUS")
    private Integer claimStatus;

    @Lob
    @Column(name = "REQUIREMENT_QUOTE")
    private String requirementQuote;

    @Column(name = "FINGERPRINT", length = 255)
    private String fingerprint;

    @Column(name = "PLACE_NOT_FOUND")
    private Boolean placeNotFound = false;

    @Column(name = "NEEDS_RECHECK")
    private Boolean needsRecheck = false;

    /**
     * Membership that created a human finding. Named {@code createdByMembership} because {@link BasicEntity}
     * already defines audit {@code createdBy} ({@code String} username). Null for machine findings.
     */
    @JoinColumn(name = "CREATED_BY_MEMBERSHIP_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership createdByMembership;

    @JoinColumn(name = "GLOSSARY_ENTRY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private DictionaryEntry glossaryEntry;

    public Article getArticle() {
        return article;
    }

    public void setArticle(Article article) {
        this.article = article;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public CheckRun getRun() {
        return run;
    }

    public void setRun(CheckRun run) {
        this.run = run;
    }

    public FindingType getType() {
        return type == null ? null : FindingType.fromId(type);
    }

    public void setType(FindingType type) {
        this.type = type == null ? null : type.getId();
    }

    public FindingSeverity getSeverity() {
        return severity == null ? null : FindingSeverity.fromId(severity);
    }

    public void setSeverity(FindingSeverity severity) {
        this.severity = severity == null ? null : severity.getId();
    }

    @InstanceName
    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }

    public String getSuggestion() {
        return suggestion;
    }

    public void setSuggestion(String suggestion) {
        this.suggestion = suggestion;
    }

    public Boolean getAutoFix() {
        return autoFix;
    }

    public void setAutoFix(Boolean autoFix) {
        this.autoFix = autoFix == null ? false : autoFix;
    }

    public FindingStatus getStatus() {
        return status == null ? null : FindingStatus.fromId(status);
    }

    public void setStatus(FindingStatus status) {
        this.status = status == null ? null : status.getId();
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

    public String getDecisionComment() {
        return decisionComment;
    }

    public void setDecisionComment(String decisionComment) {
        this.decisionComment = decisionComment;
    }

    public FactVerdict getFactVerdict() {
        return factVerdict == null ? null : FactVerdict.fromId(factVerdict);
    }

    public void setFactVerdict(FactVerdict factVerdict) {
        this.factVerdict = factVerdict == null ? null : factVerdict.getId();
    }

    public ClaimStatus getClaimStatus() {
        return claimStatus == null ? null : ClaimStatus.fromId(claimStatus);
    }

    public void setClaimStatus(ClaimStatus claimStatus) {
        this.claimStatus = claimStatus == null ? null : claimStatus.getId();
    }

    public String getRequirementQuote() {
        return requirementQuote;
    }

    public void setRequirementQuote(String requirementQuote) {
        this.requirementQuote = requirementQuote;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public void setFingerprint(String fingerprint) {
        this.fingerprint = fingerprint;
    }

    public Boolean getPlaceNotFound() {
        return placeNotFound;
    }

    public void setPlaceNotFound(Boolean placeNotFound) {
        this.placeNotFound = placeNotFound == null ? false : placeNotFound;
    }

    public Boolean getNeedsRecheck() {
        return needsRecheck;
    }

    public void setNeedsRecheck(Boolean needsRecheck) {
        this.needsRecheck = needsRecheck == null ? false : needsRecheck;
    }

    public Membership getCreatedByMembership() {
        return createdByMembership;
    }

    public void setCreatedByMembership(Membership createdByMembership) {
        this.createdByMembership = createdByMembership;
    }

    public DictionaryEntry getGlossaryEntry() {
        return glossaryEntry;
    }

    public void setGlossaryEntry(DictionaryEntry glossaryEntry) {
        this.glossaryEntry = glossaryEntry;
    }
}