// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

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
@Table(name = "EDITLAB_CHECK_RUN", indexes = {
        @Index(name = "IDX_EDITLAB_CHECK_RUN_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_CHECK_RUN_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_CHECK_RUN_TEXT_VERSION", columnList = "TEXT_VERSION_ID"),
        @Index(name = "IDX_EDITLAB_CHECK_RUN_INITIATOR", columnList = "INITIATOR_ID"),
        @Index(name = "IDX_EDITLAB_CHECK_RUN_ARTICLE_CHECK_TYPE_STATUS",
                columnList = "ARTICLE_ID, CHECK_TYPE, STATUS")
})
@Entity(name = "editlab_CheckRun")
public class CheckRun extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; kept equal to {@code article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    /**
     * Committed text version under check. Named {@code textVersion} because {@link BasicEntity} already defines
     * optimistic-lock {@code version} ({@code Integer}).
     */
    @NotNull
    @JoinColumn(name = "TEXT_VERSION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private TextVersion textVersion;

    @NotNull
    @Column(name = "CHECK_TYPE", nullable = false, length = 50)
    private String checkType;

    @NotNull
    @Column(name = "SCOPE", nullable = false, length = 50)
    private String scope;

    @Lob
    @Column(name = "BLOCK_IDS")
    private String blockIds;

    @JoinColumn(name = "INITIATOR_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership initiator;

    @NotNull
    @Column(name = "SELF_CHECK", nullable = false)
    private Boolean selfCheck = false;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = CheckRunStatus.QUEUED.getId();

    @Column(name = "STARTED_AT")
    private OffsetDateTime startedAt;

    @Column(name = "FINISHED_AT")
    private OffsetDateTime finishedAt;

    @Column(name = "ERROR", length = 2000)
    private String error;

    @Column(name = "WAVE")
    private Integer wave;

    @Lob
    @Column(name = "REPORT")
    private String report;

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

    public TextVersion getTextVersion() {
        return textVersion;
    }

    public void setTextVersion(TextVersion textVersion) {
        this.textVersion = textVersion;
    }

    public CheckType getCheckType() {
        return checkType == null ? null : CheckType.fromId(checkType);
    }

    public void setCheckType(CheckType checkType) {
        this.checkType = checkType == null ? null : checkType.getId();
    }

    public RunScope getScope() {
        return scope == null ? null : RunScope.fromId(scope);
    }

    public void setScope(RunScope scope) {
        this.scope = scope == null ? null : scope.getId();
    }

    public String getBlockIds() {
        return blockIds;
    }

    public void setBlockIds(String blockIds) {
        this.blockIds = blockIds;
    }

    public Membership getInitiator() {
        return initiator;
    }

    public void setInitiator(Membership initiator) {
        this.initiator = initiator;
    }

    public Boolean getSelfCheck() {
        return selfCheck;
    }

    public void setSelfCheck(Boolean selfCheck) {
        this.selfCheck = selfCheck;
    }

    public CheckRunStatus getStatus() {
        return status == null ? null : CheckRunStatus.fromId(status);
    }

    public void setStatus(CheckRunStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(OffsetDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public Integer getWave() {
        return wave;
    }

    public void setWave(Integer wave) {
        this.wave = wave;
    }

    public String getReport() {
        return report;
    }

    public void setReport(String report) {
        this.report = report;
    }
}