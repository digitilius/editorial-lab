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
import java.util.UUID;

/** Publication metadata for an article (channel-agnostic; adapter in 9.14). */
@JmixEntity
@Table(name = "EDITLAB_ARTICLE_PUBLICATION", indexes = {
        @Index(name = "IDX_EDITLAB_ARTICLE_PUBLICATION_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_ArticlePublication")
public class ArticlePublication extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false, unique = true)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    @Column(name = "TARGET_ID")
    private UUID targetId;

    @Lob
    @Column(name = "CATEGORIES_JSON")
    private String categoriesJson;

    @Lob
    @Column(name = "TAGS_JSON")
    private String tagsJson;

    @Lob
    @Column(name = "ATTRIBUTION")
    private String attribution;

    @Column(name = "ORIGINAL_PUBLISHED_AT")
    private OffsetDateTime originalPublishedAt;

    @Lob
    @Column(name = "EDITOR_NOTE")
    private String editorNote;

    @Column(name = "AI_DISCLOSURE")
    private Boolean aiDisclosure = false;

    @Column(name = "EXTERNAL_URL", length = 2048)
    private String externalUrl;

    @Column(name = "EXTERNAL_ID", length = 255)
    private String externalId;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public Article getArticle() {
        return article;
    }

    public void setArticle(Article article) {
        this.article = article;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public void setTargetId(UUID targetId) {
        this.targetId = targetId;
    }

    public String getCategoriesJson() {
        return categoriesJson;
    }

    public void setCategoriesJson(String categoriesJson) {
        this.categoriesJson = categoriesJson;
    }

    public String getTagsJson() {
        return tagsJson;
    }

    public void setTagsJson(String tagsJson) {
        this.tagsJson = tagsJson;
    }

    public String getAttribution() {
        return attribution;
    }

    public void setAttribution(String attribution) {
        this.attribution = attribution;
    }

    public OffsetDateTime getOriginalPublishedAt() {
        return originalPublishedAt;
    }

    public void setOriginalPublishedAt(OffsetDateTime originalPublishedAt) {
        this.originalPublishedAt = originalPublishedAt;
    }

    public String getEditorNote() {
        return editorNote;
    }

    public void setEditorNote(String editorNote) {
        this.editorNote = editorNote;
    }

    public Boolean getAiDisclosure() {
        return aiDisclosure;
    }

    public void setAiDisclosure(Boolean aiDisclosure) {
        this.aiDisclosure = aiDisclosure;
    }

    public String getExternalUrl() {
        return externalUrl;
    }

    public void setExternalUrl(String externalUrl) {
        this.externalUrl = externalUrl;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }
}
