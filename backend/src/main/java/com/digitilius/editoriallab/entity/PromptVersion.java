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

import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_PROMPT_VERSION", indexes = {
        @Index(name = "IDX_EDITLAB_PROMPT_VERSION_PROMPT", columnList = "PROMPT_ID"),
        @Index(name = "IDX_UNQ_EDITLAB_PROMPT_VERSION_PROMPT_NUMBER",
                columnList = "PROMPT_ID, NUMBER", unique = true)
})
@Entity(name = "editlab_PromptVersion")
public class PromptVersion extends BasicEntity {

    @NotNull
    @JoinColumn(name = "PROMPT_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Prompt prompt;

    @NotNull
    @Column(name = "NUMBER", nullable = false)
    private Integer number;

    @NotNull
    @Lob
    @Column(name = "TEXT", nullable = false)
    private String text;

    @Column(name = "MODEL")
    private String model;

    @Lob
    @Column(name = "PARAMS")
    private String params;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = PromptStatus.DRAFT.getId();

    @JoinColumn(name = "AUTHOR_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private User author;

    @JoinColumn(name = "REVIEWER_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private User reviewer;

    @Lob
    @Column(name = "REVIEW_COMMENT")
    private String reviewComment;

    @Column(name = "REVIEWED_AT")
    private OffsetDateTime reviewedAt;

    @Column(name = "APPROVED_AT")
    private OffsetDateTime approvedAt;

    @Column(name = "RETIRED_AT")
    private OffsetDateTime retiredAt;

    @InstanceName
    @DependsOnProperties({"prompt", "number"})
    public String getDisplayName() {
        String promptCode = prompt != null ? prompt.getCode() : null;
        return promptCode != null ? promptCode + " #" + number : String.valueOf(number);
    }

    public Prompt getPrompt() {
        return prompt;
    }

    public void setPrompt(Prompt prompt) {
        this.prompt = prompt;
    }

    public Integer getNumber() {
        return number;
    }

    public void setNumber(Integer number) {
        this.number = number;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getParams() {
        return params;
    }

    public void setParams(String params) {
        this.params = params;
    }

    public PromptStatus getStatus() {
        return status == null ? null : PromptStatus.fromId(status);
    }

    public void setStatus(PromptStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public User getAuthor() {
        return author;
    }

    public void setAuthor(User author) {
        this.author = author;
    }

    public User getReviewer() {
        return reviewer;
    }

    public void setReviewer(User reviewer) {
        this.reviewer = reviewer;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public void setReviewComment(String reviewComment) {
        this.reviewComment = reviewComment;
    }

    public OffsetDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(OffsetDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public OffsetDateTime getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(OffsetDateTime approvedAt) {
        this.approvedAt = approvedAt;
    }

    public OffsetDateTime getRetiredAt() {
        return retiredAt;
    }

    public void setRetiredAt(OffsetDateTime retiredAt) {
        this.retiredAt = retiredAt;
    }
}