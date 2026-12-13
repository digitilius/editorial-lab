// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.FileRef;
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

@JmixEntity
@Table(name = "EDITLAB_IMPORT", indexes = {
        @Index(name = "IDX_EDITLAB_IMPORT_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_IMPORT_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_IMPORT_RESULT_VERSION", columnList = "RESULT_VERSION_ID")
})
@Entity(name = "editlab_Import")
public class Import extends BasicEntity {

    @JoinColumn(name = "ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article article;

    /**
     * Own editorial office for row-level isolation; application services must keep it equal to the import's
     * article office when {@code article} is set (imports may exist before an article is linked).
     */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "SOURCE_KIND", nullable = false, length = 50)
    private String sourceKind;

    @Column(name = "FILE_", length = 1024)
    private FileRef file;

    @Column(name = "CONVERTER", length = 50)
    private String converter;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = ImportStatus.PENDING.getId();

    @Lob
    @Column(name = "WARNINGS")
    private String warnings;

    @JoinColumn(name = "RESULT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private TextVersion resultVersion;

    /** Converted ProseMirror document, kept until an article is created from the import. */
    @Lob
    @Column(name = "DOCUMENT_")
    private String document;

    /** Staged images as a JSON array of {@code {mediaId, file, alt}}; they become {@code Media} of the article. */
    @Lob
    @Column(name = "STAGED_MEDIA")
    private String stagedMedia;

    @InstanceName
    @DependsOnProperties({"sourceKind", "status"})
    public String getDisplayName() {
        ImportFormat format = getSourceKind();
        ImportStatus importStatus = getStatus();
        if (format == null || importStatus == null) {
            return null;
        }
        return format.getId() + " / " + importStatus.getId();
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

    public ImportFormat getSourceKind() {
        return sourceKind == null ? null : ImportFormat.fromId(sourceKind);
    }

    public void setSourceKind(ImportFormat sourceKind) {
        this.sourceKind = sourceKind == null ? null : sourceKind.getId();
    }

    public FileRef getFile() {
        return file;
    }

    public void setFile(FileRef file) {
        this.file = file;
    }

    public Converter getConverter() {
        return converter == null ? null : Converter.fromId(converter);
    }

    public void setConverter(Converter converter) {
        this.converter = converter == null ? null : converter.getId();
    }

    public ImportStatus getStatus() {
        return status == null ? null : ImportStatus.fromId(status);
    }

    public void setStatus(ImportStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public String getWarnings() {
        return warnings;
    }

    public void setWarnings(String warnings) {
        this.warnings = warnings;
    }

    public TextVersion getResultVersion() {
        return resultVersion;
    }

    public void setResultVersion(TextVersion resultVersion) {
        this.resultVersion = resultVersion;
    }

    public String getDocument() {
        return document;
    }

    public void setDocument(String document) {
        this.document = document;
    }

    public String getStagedMedia() {
        return stagedMedia;
    }

    public void setStagedMedia(String stagedMedia) {
        this.stagedMedia = stagedMedia;
    }
}
