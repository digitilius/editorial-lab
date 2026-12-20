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

/** Editor decision to mark an article ready for release (panel action {@code ready}, step 5.7). */
@JmixEntity
@Table(name = "EDITLAB_RELEASE_DECISION", indexes = {
        @Index(name = "IDX_EDITLAB_RELEASE_DECISION_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_RELEASE_DECISION_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_ReleaseDecision")
public class ReleaseDecision extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @JoinColumn(name = "DECIDED_BY_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership decidedBy;

    @InstanceName
    @NotNull
    @Column(name = "DECIDED_AT", nullable = false)
    private OffsetDateTime decidedAt;

    @NotNull
    @JoinColumn(name = "TEXT_VERSION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private TextVersion textVersion;

    @Lob
    @Column(name = "COMMENT_")
    private String comment;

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

    public TextVersion getTextVersion() {
        return textVersion;
    }

    public void setTextVersion(TextVersion textVersion) {
        this.textVersion = textVersion;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }
}
