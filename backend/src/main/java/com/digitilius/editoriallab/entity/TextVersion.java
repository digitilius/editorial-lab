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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_TEXT_VERSION", uniqueConstraints = {
        @UniqueConstraint(name = "IDX_UNQ_EDITLAB_TEXT_VERSION_ARTICLE_NUMBER",
                columnNames = {"ARTICLE_ID", "NUMBER"})
}, indexes = {
        @Index(name = "IDX_EDITLAB_TEXT_VERSION_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_TEXT_VERSION_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_TEXT_VERSION_HANDOVER_FROM", columnList = "HANDOVER_FROM_ID"),
        @Index(name = "IDX_EDITLAB_TEXT_VERSION_HANDOVER_TO", columnList = "HANDOVER_TO_ID"),
        @Index(name = "IDX_EDITLAB_TEXT_VERSION_COMMITTED_BY", columnList = "COMMITTED_BY_ID")
})
@Entity(name = "editlab_TextVersion")
public class TextVersion extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /**
     * Own copy of the article editorial office for row-level isolation; application services must keep it
     * equal to {@code article.office} (same pattern as {@link DictionaryEntry#office}).
     */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "NUMBER", nullable = false)
    private Integer number;

    @NotNull
    @Lob
    @Column(name = "DOCUMENT", nullable = false)
    private String document;

    @NotNull
    @Lob
    @Column(name = "PLAIN_TEXT", nullable = false)
    private String plainText;

    @NotNull
    @Column(name = "HASH", nullable = false, length = 64)
    private String hash;

    @NotNull
    @Column(name = "REASON", nullable = false, length = 50)
    private String reason;

    @JoinColumn(name = "HANDOVER_FROM_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership handoverFrom;

    @JoinColumn(name = "HANDOVER_TO_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership handoverTo;

    @Column(name = "COMMENT_TEXT", length = 255)
    private String comment;

    @NotNull
    @JoinColumn(name = "COMMITTED_BY_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Membership committedBy;

    @NotNull
    @Column(name = "AUTHOR_KIND", nullable = false, length = 50)
    private String authorKind = AuthorKind.HUMAN.getId();

    @Column(name = "MODEL", length = 255)
    private String model;

    @JoinColumn(name = "PROMPT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private PromptVersion promptVersion;

    @InstanceName
    @DependsOnProperties({"article", "number"})
    public String getDisplayName() {
        if (article == null || number == null) {
            return null;
        }
        return "v" + number;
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

    public Integer getNumber() {
        return number;
    }

    public void setNumber(Integer number) {
        this.number = number;
    }

    public String getDocument() {
        return document;
    }

    public void setDocument(String document) {
        this.document = document;
    }

    public String getPlainText() {
        return plainText;
    }

    public void setPlainText(String plainText) {
        this.plainText = plainText;
    }

    public String getHash() {
        return hash;
    }

    public void setHash(String hash) {
        this.hash = hash;
    }

    public VersionReason getReason() {
        return reason == null ? null : VersionReason.fromId(reason);
    }

    public void setReason(VersionReason reason) {
        this.reason = reason == null ? null : reason.getId();
    }

    public Membership getHandoverFrom() {
        return handoverFrom;
    }

    public void setHandoverFrom(Membership handoverFrom) {
        this.handoverFrom = handoverFrom;
    }

    public Membership getHandoverTo() {
        return handoverTo;
    }

    public void setHandoverTo(Membership handoverTo) {
        this.handoverTo = handoverTo;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public Membership getCommittedBy() {
        return committedBy;
    }

    public void setCommittedBy(Membership committedBy) {
        this.committedBy = committedBy;
    }

    public AuthorKind getAuthorKind() {
        return authorKind == null ? null : AuthorKind.fromId(authorKind);
    }

    public void setAuthorKind(AuthorKind authorKind) {
        this.authorKind = authorKind == null ? null : authorKind.getId();
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public PromptVersion getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(PromptVersion promptVersion) {
        this.promptVersion = promptVersion;
    }
}