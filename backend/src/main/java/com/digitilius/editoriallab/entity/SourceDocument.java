// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.FileRef;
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
@Table(name = "EDITLAB_SOURCE_DOCUMENT", indexes = {
        @Index(name = "IDX_EDITLAB_SOURCE_DOCUMENT_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_SOURCE_DOCUMENT_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_SOURCE_DOCUMENT_ADDED_BY", columnList = "ADDED_BY_ID")
})
@Entity(name = "editlab_SourceDocument")
public class SourceDocument extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; application services keep {@code office == article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind;

    @Column(name = "URL", length = 2048)
    private String url;

    @Column(name = "FILE_", length = 1024)
    private FileRef file;

    @NotNull
    @InstanceName
    @Column(name = "TITLE", nullable = false, length = 255)
    private String title;

    @Lob
    @Column(name = "TEXT")
    private String text;

    @NotNull
    @JoinColumn(name = "ADDED_BY_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership addedBy;

    @NotNull
    @Column(name = "ADDED_AT", nullable = false)
    private OffsetDateTime addedAt;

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

    public SourceDocumentKind getKind() {
        return kind == null ? null : SourceDocumentKind.fromId(kind);
    }

    public void setKind(SourceDocumentKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public FileRef getFile() {
        return file;
    }

    public void setFile(FileRef file) {
        this.file = file;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public Membership getAddedBy() {
        return addedBy;
    }

    public void setAddedBy(Membership addedBy) {
        this.addedBy = addedBy;
    }

    public OffsetDateTime getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(OffsetDateTime addedAt) {
        this.addedAt = addedAt;
    }
}