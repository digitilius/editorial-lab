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

@JmixEntity
@Table(name = "EDITLAB_SOURCE", indexes = {
        @Index(name = "IDX_EDITLAB_SOURCE_FINDING", columnList = "FINDING_ID"),
        @Index(name = "IDX_EDITLAB_SOURCE_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_Source")
public class Source extends BasicEntity {

    @NotNull
    @JoinColumn(name = "FINDING_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Finding finding;

    /** Own copy of the finding office for row-level isolation; application services keep {@code office == finding.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind;

    @Column(name = "URL", length = 2048)
    private String url;

    @Column(name = "TITLE", length = 2000)
    private String title;

    @Lob
    @Column(name = "SNIPPET")
    private String snippet;

    @Column(name = "RETRIEVED_AT")
    private OffsetDateTime retrievedAt;

    /** Nullable until {@code SourceDocument} entity exists; no FK in this milestone. */
    @Column(name = "SOURCE_DOCUMENT_ID")
    private UUID sourceDocumentId;

    public Finding getFinding() {
        return finding;
    }

    public void setFinding(Finding finding) {
        this.finding = finding;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public SourceKind getKind() {
        return kind == null ? null : SourceKind.fromId(kind);
    }

    public void setKind(SourceKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSnippet() {
        return snippet;
    }

    public void setSnippet(String snippet) {
        this.snippet = snippet;
    }

    public OffsetDateTime getRetrievedAt() {
        return retrievedAt;
    }

    public void setRetrievedAt(OffsetDateTime retrievedAt) {
        this.retrievedAt = retrievedAt;
    }

    public UUID getSourceDocumentId() {
        return sourceDocumentId;
    }

    public void setSourceDocumentId(UUID sourceDocumentId) {
        this.sourceDocumentId = sourceDocumentId;
    }
}