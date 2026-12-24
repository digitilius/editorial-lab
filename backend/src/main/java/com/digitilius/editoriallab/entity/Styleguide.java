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

/**
 * Markdown editorial styleguide. {@code office == null} means a shared (platform) document; offices attach
 * guides via {@link OfficeSettings#getStyleguides()}.
 */
@JmixEntity
@Table(name = "EDITLAB_STYLEGUIDE", indexes = {
        @Index(name = "IDX_EDITLAB_STYLEGUIDE_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_Styleguide")
public class Styleguide extends BasicEntity {

    @JoinColumn(name = "OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice office;

    @NotNull
    @InstanceName
    @Column(name = "NAME", nullable = false)
    private String name;

    @Lob
    @Column(name = "DESCRIPTION")
    private String description;

    @Lob
    @Column(name = "CONTENT")
    private String content;

    @Column(name = "ACTIVE")
    private Boolean active = true;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active == null ? true : active;
    }
}