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

@JmixEntity
@Table(name = "EDITLAB_MEDIA", indexes = {
        @Index(name = "IDX_EDITLAB_MEDIA_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_MEDIA_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_Media")
public class Media extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /**
     * Own copy of the article editorial office for row-level isolation; application services must keep it
     * equal to {@code article.office}.
     */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @Column(name = "BLOCK_ID", length = 16)
    private String blockId;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind = MediaKind.IMAGE.getId();

    @NotNull
    @Column(name = "FILE_", nullable = false, length = 1024)
    private FileRef file;

    @Lob
    @Column(name = "CAPTION")
    private String caption;

    @Column(name = "ALT", length = 1024)
    private String alt;

    @InstanceName
    public FileRef getFile() {
        return file;
    }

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

    public String getBlockId() {
        return blockId;
    }

    public void setBlockId(String blockId) {
        this.blockId = blockId;
    }

    public MediaKind getKind() {
        return kind == null ? null : MediaKind.fromId(kind);
    }

    public void setKind(MediaKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public void setFile(FileRef file) {
        this.file = file;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }

    public String getAlt() {
        return alt;
    }

    public void setAlt(String alt) {
        this.alt = alt;
    }
}