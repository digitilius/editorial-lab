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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_OFFICE_FEED_SOURCE", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_OFFICE_FEED_SOURCE_OFFICE_URL", columnList = "OFFICE_ID, URL", unique = true),
        @Index(name = "IDX_EDITLAB_OFFICE_FEED_SOURCE_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_OfficeFeedSource")
public class OfficeFeedSource extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @Column(name = "TITLE", length = 255)
    private String title;

    @NotNull
    @Column(name = "URL", nullable = false, length = 2048)
    private String url;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind = OfficeFeedSourceKind.RSS.getId();

    @Column(name = "ACTIVE")
    private Boolean active = true;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public OfficeFeedSourceKind getKind() {
        return kind == null ? null : OfficeFeedSourceKind.fromId(kind);
    }

    public void setKind(OfficeFeedSourceKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public Boolean getActive() {
        return active == null ? true : active;
    }

    public void setActive(Boolean active) {
        this.active = active == null ? true : active;
    }

    @InstanceName
    @DependsOnProperties({"title", "url"})
    public String getInstanceName() {
        if (title != null && !title.isBlank()) {
            return title;
        }
        return url;
    }
}