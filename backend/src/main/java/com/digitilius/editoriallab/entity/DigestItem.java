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
@Table(name = "EDITLAB_DIGEST_ITEM", indexes = {
        @Index(name = "IDX_EDITLAB_DIGEST_ITEM_DIGEST", columnList = "DIGEST_ID")
})
@Entity(name = "editlab_DigestItem")
public class DigestItem extends BasicEntity {

    @NotNull
    @JoinColumn(name = "DIGEST_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Digest digest;

    @JoinColumn(name = "FEED_SOURCE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private OfficeFeedSource feedSource;

    @NotNull
    @Column(name = "TITLE", nullable = false, length = 255)
    private String title;

    @Column(name = "SOURCE_URL", length = 2048)
    private String sourceUrl;

    @Column(name = "PUBLISHED_AT")
    private OffsetDateTime publishedAt;

    @Lob
    @Column(name = "SUMMARY")
    private String summary;

    @Lob
    @Column(name = "RECOMMENDATION")
    private String recommendation;

    @Column(name = "SELECTED")
    private Boolean selected = false;

    @Column(name = "TRANSLATION_MODE", length = 50)
    private String translationMode;

    @Lob
    @Column(name = "ASSISTANT_NOTE")
    private String assistantNote;

    @JoinColumn(name = "CREATED_ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article createdArticle;

    public Digest getDigest() {
        return digest;
    }

    public void setDigest(Digest digest) {
        this.digest = digest;
    }

    public OfficeFeedSource getFeedSource() {
        return feedSource;
    }

    public void setFeedSource(OfficeFeedSource feedSource) {
        this.feedSource = feedSource;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    public OffsetDateTime getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(OffsetDateTime publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getRecommendation() {
        return recommendation;
    }

    public void setRecommendation(String recommendation) {
        this.recommendation = recommendation;
    }

    public Boolean getSelected() {
        return selected == null ? false : selected;
    }

    public void setSelected(Boolean selected) {
        this.selected = selected == null ? false : selected;
    }

    public TranslationMode getTranslationMode() {
        return translationMode == null ? null : TranslationMode.fromId(translationMode);
    }

    public void setTranslationMode(TranslationMode translationMode) {
        this.translationMode = translationMode == null ? null : translationMode.getId();
    }

    public String getAssistantNote() {
        return assistantNote;
    }

    public void setAssistantNote(String assistantNote) {
        this.assistantNote = assistantNote;
    }

    public Article getCreatedArticle() {
        return createdArticle;
    }

    public void setCreatedArticle(Article createdArticle) {
        this.createdArticle = createdArticle;
    }

    @InstanceName
    @DependsOnProperties({"title"})
    public String getInstanceName() {
        return title;
    }
}