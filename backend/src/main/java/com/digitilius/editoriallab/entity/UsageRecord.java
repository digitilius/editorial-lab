// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_USAGE_RECORD", indexes = {
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_OFFICE_AT", columnList = "OFFICE_ID, OCCURRED_AT"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_RUN", columnList = "RUN_ID"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_MEMBERSHIP", columnList = "MEMBERSHIP_ID"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_CONNECTION", columnList = "CONNECTION_ID"),
        @Index(name = "IDX_EDITLAB_USAGE_RECORD_PROMPT_VERSION", columnList = "PROMPT_VERSION_ID")
})
@Entity(name = "editlab_UsageRecord")
public class UsageRecord extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @JoinColumn(name = "RUN_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private CheckRun run;

    @JoinColumn(name = "ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article article;

    @Column(name = "BLOCK_ID")
    private String blockId;

    @JoinColumn(name = "MEMBERSHIP_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership membership;

    @NotNull
    @JoinColumn(name = "CONNECTION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private ModelConnection connection;

    @NotNull
    @Column(name = "OWN_KEY", nullable = false)
    private Boolean ownKey = false;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind;

    @NotNull
    @Column(name = "INPUT_TOKENS", nullable = false)
    private Integer inputTokens = 0;

    @NotNull
    @Column(name = "OUTPUT_TOKENS", nullable = false)
    private Integer outputTokens = 0;

    @NotNull
    @Column(name = "SEARCH_CALLS", nullable = false)
    private Integer searchCalls = 0;

    @Column(name = "COST_RUB", precision = 19, scale = 2)
    private BigDecimal costRub;

    @NotNull
    @Column(name = "OCCURRED_AT", nullable = false)
    private OffsetDateTime at;

    @NotNull
    @Column(name = "PURPOSE", nullable = false, length = 50)
    private String purpose;

    @JoinColumn(name = "PROMPT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private PromptVersion promptVersion;

    @NotNull
    @Column(name = "ATTEMPT", nullable = false)
    private Integer attempt = 1;

    @NotNull
    @Column(name = "ESTIMATED", nullable = false)
    private Boolean estimated = false;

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

    public Article getArticle() {
        return article;
    }

    public void setArticle(Article article) {
        this.article = article;
    }

    public String getBlockId() {
        return blockId;
    }

    public void setBlockId(String blockId) {
        this.blockId = blockId;
    }

    public Membership getMembership() {
        return membership;
    }

    public void setMembership(Membership membership) {
        this.membership = membership;
    }

    public ModelConnection getConnection() {
        return connection;
    }

    public void setConnection(ModelConnection connection) {
        this.connection = connection;
    }

    public Boolean getOwnKey() {
        return ownKey;
    }

    public void setOwnKey(Boolean ownKey) {
        this.ownKey = ownKey;
    }

    public UsageKind getKind() {
        return kind == null ? null : UsageKind.fromId(kind);
    }

    public void setKind(UsageKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public Integer getInputTokens() {
        return inputTokens;
    }

    public void setInputTokens(Integer inputTokens) {
        this.inputTokens = inputTokens;
    }

    public Integer getOutputTokens() {
        return outputTokens;
    }

    public void setOutputTokens(Integer outputTokens) {
        this.outputTokens = outputTokens;
    }

    public Integer getSearchCalls() {
        return searchCalls;
    }

    public void setSearchCalls(Integer searchCalls) {
        this.searchCalls = searchCalls;
    }

    public BigDecimal getCostRub() {
        return costRub;
    }

    public void setCostRub(BigDecimal costRub) {
        this.costRub = costRub;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }

    public Purpose getPurpose() {
        return purpose == null ? null : Purpose.fromId(purpose);
    }

    public void setPurpose(Purpose purpose) {
        this.purpose = purpose == null ? null : purpose.getId();
    }

    public PromptVersion getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(PromptVersion promptVersion) {
        this.promptVersion = promptVersion;
    }

    public Integer getAttempt() {
        return attempt;
    }

    public void setAttempt(Integer attempt) {
        this.attempt = attempt;
    }

    public Boolean getEstimated() {
        return estimated;
    }

    public void setEstimated(Boolean estimated) {
        this.estimated = estimated;
    }
}