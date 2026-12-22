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

@JmixEntity
@Table(name = "EDITLAB_CHAT_MESSAGE", indexes = {
        @Index(name = "IDX_EDITLAB_CHAT_MESSAGE_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_CHAT_MESSAGE_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_CHAT_MESSAGE_ARTICLE_AT", columnList = "ARTICLE_ID, AT_")
})
@Entity(name = "editlab_ChatMessage")
public class ChatMessage extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; application services keep {@code office == article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "AUTHOR_KIND", nullable = false, length = 50)
    private String authorKind = AuthorKind.HUMAN.getId();

    @JoinColumn(name = "MEMBERSHIP_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership membership;

    @NotNull
    @Lob
    @Column(name = "TEXT", nullable = false)
    private String text;

    @Lob
    @Column(name = "BLOCK_REFS")
    private String blockRefs;

    @Lob
    @Column(name = "FINDING_REFS")
    private String findingRefs;

    @Lob
    @Column(name = "PROPOSED_CHANGE")
    private String proposedChange;

    @Column(name = "PROPOSAL_STATUS", length = 50)
    private String proposalStatus;

    @NotNull
    @Column(name = "INTERRUPTED", nullable = false)
    private Boolean interrupted = false;

    @JoinColumn(name = "PROMPT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private PromptVersion promptVersion;

    @NotNull
    @Column(name = "AT_", nullable = false)
    private OffsetDateTime at;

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

    public AuthorKind getAuthorKind() {
        return authorKind == null ? null : AuthorKind.fromId(authorKind);
    }

    public void setAuthorKind(AuthorKind authorKind) {
        this.authorKind = authorKind == null ? null : authorKind.getId();
    }

    public Membership getMembership() {
        return membership;
    }

    public void setMembership(Membership membership) {
        this.membership = membership;
    }

    @InstanceName
    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getBlockRefs() {
        return blockRefs;
    }

    public void setBlockRefs(String blockRefs) {
        this.blockRefs = blockRefs;
    }

    public String getFindingRefs() {
        return findingRefs;
    }

    public void setFindingRefs(String findingRefs) {
        this.findingRefs = findingRefs;
    }

    public String getProposedChange() {
        return proposedChange;
    }

    public void setProposedChange(String proposedChange) {
        this.proposedChange = proposedChange;
    }

    public ProposalStatus getProposalStatus() {
        return proposalStatus == null ? null : ProposalStatus.fromId(proposalStatus);
    }

    public void setProposalStatus(ProposalStatus proposalStatus) {
        this.proposalStatus = proposalStatus == null ? null : proposalStatus.getId();
    }

    public Boolean getInterrupted() {
        return interrupted;
    }

    public void setInterrupted(Boolean interrupted) {
        this.interrupted = interrupted;
    }

    public PromptVersion getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(PromptVersion promptVersion) {
        this.promptVersion = promptVersion;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }
}