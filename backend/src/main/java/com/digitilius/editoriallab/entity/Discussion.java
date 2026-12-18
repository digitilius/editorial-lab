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
@Table(name = "EDITLAB_DISCUSSION", indexes = {
        @Index(name = "IDX_EDITLAB_DISCUSSION_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_DISCUSSION_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_DISCUSSION_FINDING", columnList = "FINDING_ID"),
        @Index(name = "IDX_EDITLAB_DISCUSSION_AUTHOR", columnList = "AUTHOR_ID"),
        @Index(name = "IDX_EDITLAB_DISCUSSION_PARENT", columnList = "PARENT_ID"),
        @Index(name = "IDX_EDITLAB_DISCUSSION_FINDING_CREATED", columnList = "FINDING_ID, CREATED_DATE")
})
@Entity(name = "editlab_Discussion")
public class Discussion extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; application services keep {@code office == article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @JoinColumn(name = "FINDING_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Finding finding;

    @NotNull
    @JoinColumn(name = "AUTHOR_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership author;

    @NotNull
    @Lob
    @Column(name = "TEXT", nullable = false)
    private String text;

    @JoinColumn(name = "PARENT_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Discussion parent;

    @NotNull
    @Column(name = "RESOLVED", nullable = false)
    private Boolean resolved = false;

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

    public Finding getFinding() {
        return finding;
    }

    public void setFinding(Finding finding) {
        this.finding = finding;
    }

    public Membership getAuthor() {
        return author;
    }

    public void setAuthor(Membership author) {
        this.author = author;
    }

    @InstanceName
    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public Discussion getParent() {
        return parent;
    }

    public void setParent(Discussion parent) {
        this.parent = parent;
    }

    public Boolean getResolved() {
        return resolved;
    }

    public void setResolved(Boolean resolved) {
        this.resolved = resolved;
    }
}