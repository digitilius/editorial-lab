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

@JmixEntity
@Table(name = "EDITLAB_ANCHOR", indexes = {
        @Index(name = "IDX_EDITLAB_ANCHOR_FINDING", columnList = "FINDING_ID"),
        @Index(name = "IDX_EDITLAB_ANCHOR_TEXT_VERSION", columnList = "TEXT_VERSION_ID"),
        @Index(name = "IDX_EDITLAB_ANCHOR_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_ANCHOR_FINDING_TEXT_VERSION", columnList = "FINDING_ID, TEXT_VERSION_ID")
})
@Entity(name = "editlab_Anchor")
public class Anchor extends BasicEntity {

    @NotNull
    @JoinColumn(name = "FINDING_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Finding finding;

    /** Own copy of the finding office for row-level isolation; application services keep {@code office == finding.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    /**
     * Committed text version the offsets refer to. Named {@code textVersion} because {@link BasicEntity} already
     * defines optimistic-lock {@code version} ({@code Integer}).
     */
    @NotNull
    @JoinColumn(name = "TEXT_VERSION_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private TextVersion textVersion;

    @NotNull
    @Column(name = "BLOCK_ID", nullable = false, length = 16)
    private String blockId;

    @NotNull
    @Column(name = "START_OFFSET", nullable = false)
    private Integer startOffset;

    @NotNull
    @Column(name = "END_OFFSET", nullable = false)
    private Integer endOffset;

    @NotNull
    @Lob
    @Column(name = "QUOTE", nullable = false)
    private String quote;

    @Column(name = "PREFIX", length = 32)
    private String prefix;

    @Column(name = "SUFFIX", length = 32)
    private String suffix;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = AnchorStatus.EXACT.getId();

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

    public TextVersion getTextVersion() {
        return textVersion;
    }

    public void setTextVersion(TextVersion textVersion) {
        this.textVersion = textVersion;
    }

    public String getBlockId() {
        return blockId;
    }

    public void setBlockId(String blockId) {
        this.blockId = blockId;
    }

    public Integer getStartOffset() {
        return startOffset;
    }

    public void setStartOffset(Integer startOffset) {
        this.startOffset = startOffset;
    }

    public Integer getEndOffset() {
        return endOffset;
    }

    public void setEndOffset(Integer endOffset) {
        this.endOffset = endOffset;
    }

    public String getQuote() {
        return quote;
    }

    public void setQuote(String quote) {
        this.quote = quote;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getSuffix() {
        return suffix;
    }

    public void setSuffix(String suffix) {
        this.suffix = suffix;
    }

    public AnchorStatus getStatus() {
        return status == null ? null : AnchorStatus.fromId(status);
    }

    public void setStatus(AnchorStatus status) {
        this.status = status == null ? null : status.getId();
    }
}