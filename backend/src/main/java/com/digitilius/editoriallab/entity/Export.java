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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_EXPORT", indexes = {
        @Index(name = "IDX_EDITLAB_EXPORT_VERSION", columnList = "VERSION_ID"),
        @Index(name = "IDX_EDITLAB_EXPORT_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_EXPORT_CREATED_BY_MEMBERSHIP", columnList = "CREATED_BY_MEMBERSHIP_ID")
})
@Entity(name = "editlab_Export")
public class Export extends BasicEntity {

    /**
     * Text version being exported. Named {@code textVersion} because {@link BasicEntity} already defines
     * optimistic-lock {@code version} ({@code Integer}).
     */
    @NotNull
    @JoinColumn(name = "VERSION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private TextVersion textVersion;

    /**
     * Own copy of the version article editorial office for row-level isolation; application services must keep it
     * equal to {@code textVersion.office}.
     */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "FORMAT", nullable = false, length = 50)
    private String format;

    @Column(name = "FILE_", length = 1024)
    private FileRef file;

    /**
     * Membership that requested the export. Named {@code createdByMembership} because {@link BasicEntity}
     * already defines audit {@code createdBy} ({@code String} username).
     */
    @NotNull
    @JoinColumn(name = "CREATED_BY_MEMBERSHIP_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership createdByMembership;

    @InstanceName
    public ExportFormat getFormat() {
        return format == null ? null : ExportFormat.fromId(format);
    }

    public TextVersion getTextVersion() {
        return textVersion;
    }

    public void setTextVersion(TextVersion textVersion) {
        this.textVersion = textVersion;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public void setFormat(ExportFormat format) {
        this.format = format == null ? null : format.getId();
    }

    public FileRef getFile() {
        return file;
    }

    public void setFile(FileRef file) {
        this.file = file;
    }

    public Membership getCreatedByMembership() {
        return createdByMembership;
    }

    public void setCreatedByMembership(Membership createdByMembership) {
        this.createdByMembership = createdByMembership;
    }
}