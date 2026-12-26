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

import java.time.LocalDate;
import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_ARTICLE", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_ARTICLE_OFFICE_NUMBER", columnList = "OFFICE_ID, NUMBER", unique = true),
        @Index(name = "IDX_EDITLAB_ARTICLE_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_ARTICLE_AUTHOR", columnList = "AUTHOR_ID"),
        @Index(name = "IDX_EDITLAB_ARTICLE_CURRENT_ASSIGNEE", columnList = "CURRENT_ASSIGNEE_ID"),
        @Index(name = "IDX_EDITLAB_ARTICLE_PROFILE", columnList = "PROFILE_ID"),
        @Index(name = "IDX_EDITLAB_ARTICLE_CURRENT_VERSION", columnList = "CURRENT_VERSION_ID"),
        @Index(name = "IDX_EDITLAB_ARTICLE_REJECTED_BY", columnList = "REJECTED_BY_ID")
})
@Entity(name = "editlab_Article")
public class Article extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @Column(name = "NUMBER", nullable = false)
    private Long number;

    @InstanceName
    @NotNull
    @Column(name = "TITLE", nullable = false, length = 255)
    private String title;

    @NotNull
    @Column(name = "STATE", nullable = false)
    private Integer state = ArticleState.DRAFT.getId();

    @NotNull
    @JoinColumn(name = "AUTHOR_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership author;

    @JoinColumn(name = "CURRENT_ASSIGNEE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership currentAssignee;

    @JoinColumn(name = "PROFILE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private ArticleProfile profile;

    @Lob
    @Column(name = "REQUIREMENTS_TEXT")
    private String requirementsText;

    @Column(name = "DEADLINE")
    private LocalDate deadline;

    @Column(name = "SOURCE", length = 50)
    private String source;

    @JoinColumn(name = "DIGEST_ITEM_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private DigestItem digestItem;

    @Column(name = "TRANSLATION_MODE", length = 50)
    private String translationMode;

    @Column(name = "SOURCE_LANGUAGE", length = 16)
    private String sourceLanguage;

    @JoinColumn(name = "CURRENT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private TextVersion currentVersion;

    @Lob
    @Column(name = "WORKING_DRAFT")
    private String workingDraft;

    @Column(name = "WORKING_DRAFT_DIRTY")
    private Boolean workingDraftDirty = false;

    @NotNull
    @Column(name = "DRAFT_REVISION", nullable = false)
    private Integer draftRevision = 0;

    @Column(name = "PROCESS_INSTANCE_ID", length = 255)
    private String processInstanceId;

    @Lob
    @Column(name = "OUTLINE")
    private String outline;

    @Column(name = "PUBLISHED_AT")
    private OffsetDateTime publishedAt;

    @Column(name = "PUBLISHED_URL", length = 2048)
    private String publishedUrl;

    @Lob
    @Column(name = "REJECT_REASON")
    private String rejectReason;

    @JoinColumn(name = "REJECTED_BY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership rejectedBy;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public Long getNumber() {
        return number;
    }

    public void setNumber(Long number) {
        this.number = number;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public ArticleState getState() {
        return state == null ? null : ArticleState.fromId(state);
    }

    public void setState(ArticleState state) {
        this.state = state == null ? null : state.getId();
    }

    public Membership getAuthor() {
        return author;
    }

    public void setAuthor(Membership author) {
        this.author = author;
    }

    public Membership getCurrentAssignee() {
        return currentAssignee;
    }

    public void setCurrentAssignee(Membership currentAssignee) {
        this.currentAssignee = currentAssignee;
    }

    public ArticleProfile getProfile() {
        return profile;
    }

    public void setProfile(ArticleProfile profile) {
        this.profile = profile;
    }

    public String getRequirementsText() {
        return requirementsText;
    }

    public void setRequirementsText(String requirementsText) {
        this.requirementsText = requirementsText;
    }

    public LocalDate getDeadline() {
        return deadline;
    }

    public void setDeadline(LocalDate deadline) {
        this.deadline = deadline;
    }

    public ArticleSource getSource() {
        return source == null ? null : ArticleSource.fromId(source);
    }

    public void setSource(ArticleSource source) {
        this.source = source == null ? null : source.getId();
    }

    public TextVersion getCurrentVersion() {
        return currentVersion;
    }

    public void setCurrentVersion(TextVersion currentVersion) {
        this.currentVersion = currentVersion;
    }

    public String getWorkingDraft() {
        return workingDraft;
    }

    public void setWorkingDraft(String workingDraft) {
        this.workingDraft = workingDraft;
    }

    public Boolean getWorkingDraftDirty() {
        return workingDraftDirty;
    }

    public void setWorkingDraftDirty(Boolean workingDraftDirty) {
        this.workingDraftDirty = workingDraftDirty == null ? false : workingDraftDirty;
    }

    public Integer getDraftRevision() {
        return draftRevision;
    }

    public void setDraftRevision(Integer draftRevision) {
        this.draftRevision = draftRevision;
    }

    public String getProcessInstanceId() {
        return processInstanceId;
    }

    public void setProcessInstanceId(String processInstanceId) {
        this.processInstanceId = processInstanceId;
    }

    public String getOutline() {
        return outline;
    }

    public void setOutline(String outline) {
        this.outline = outline;
    }

    public OffsetDateTime getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(OffsetDateTime publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getPublishedUrl() {
        return publishedUrl;
    }

    public void setPublishedUrl(String publishedUrl) {
        this.publishedUrl = publishedUrl;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public void setRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
    }

    public Membership getRejectedBy() {
        return rejectedBy;
    }

    public void setRejectedBy(Membership rejectedBy) {
        this.rejectedBy = rejectedBy;
    }

    public DigestItem getDigestItem() {
        return digestItem;
    }

    public void setDigestItem(DigestItem digestItem) {
        this.digestItem = digestItem;
    }

    public TranslationMode getTranslationMode() {
        return translationMode == null ? null : TranslationMode.fromId(translationMode);
    }

    public void setTranslationMode(TranslationMode translationMode) {
        this.translationMode = translationMode == null ? null : translationMode.getId();
    }

    public String getSourceLanguage() {
        return sourceLanguage;
    }

    public void setSourceLanguage(String sourceLanguage) {
        this.sourceLanguage = sourceLanguage;
    }
}