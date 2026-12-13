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
import java.util.UUID;

@JmixEntity
@Table(name = "EDITLAB_EVENT", indexes = {
        @Index(name = "IDX_EDITLAB_EVENT_OFFICE_AT", columnList = "OFFICE_ID, OCCURRED_AT"),
        @Index(name = "IDX_EDITLAB_EVENT_ARTICLE_AT", columnList = "ARTICLE_ID, OCCURRED_AT"),
        @Index(name = "IDX_EDITLAB_EVENT_ACTOR", columnList = "ACTOR_ID")
})
@Entity(name = "editlab_Event")
public class Event extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @JoinColumn(name = "ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article article;

    @JoinColumn(name = "ACTOR_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership actor;

    @NotNull
    @Column(name = "OCCURRED_AT", nullable = false)
    private OffsetDateTime at;

    @NotNull
    @Column(name = "TYPE", nullable = false, length = 50)
    private String type;

    @InstanceName
    @NotNull
    @Column(name = "SUMMARY", nullable = false, length = 500)
    private String summary;

    @Column(name = "TARGET_TYPE", length = 50)
    private String targetType;

    @Column(name = "TARGET_ID")
    private UUID targetId;

    @Lob
    @Column(name = "PAYLOAD")
    private String payload;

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

    public Membership getActor() {
        return actor;
    }

    public void setActor(Membership actor) {
        this.actor = actor;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }

    public EventType getType() {
        return type == null ? null : EventType.fromId(type);
    }

    public void setType(EventType type) {
        this.type = type == null ? null : type.getId();
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public void setTargetId(UUID targetId) {
        this.targetId = targetId;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }
}