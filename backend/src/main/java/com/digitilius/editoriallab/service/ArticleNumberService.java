// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import io.jmix.core.event.AttributeChanges;
import io.jmix.core.event.EntityChangedEvent;
import io.jmix.core.event.EntitySavingEvent;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.data.Sequence;
import io.jmix.data.Sequences;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Assigns and protects the human-readable {@linkplain Article#getNumber() article number} per editorial
 * office using Jmix {@link Sequences}.
 * <p>
 * Assignment runs on {@link EntitySavingEvent} for new articles because that event fires during
 * {@code DataManager} / repository saves <em>before</em> the insert, so {@code NUMBER} can be set while the
 * row is still transient. {@link EntityChangedEvent} for creates runs closer to commit, after the insert
 * would already require a non-null value.
 * <p>
 * Immutability is enforced on {@link EntityChangedEvent} before commit (same pattern as
 * {@link MembershipService}), so updates that change {@code number} roll back on every save path.
 */
@Service("editlab_ArticleNumberService")
public class ArticleNumberService {

    static final String SEQUENCE_PREFIX = "editlab_article_";

    private final Sequences sequences;

    public ArticleNumberService(Sequences sequences) {
        this.sequences = sequences;
    }

    /**
     * Returns the Jmix sequence name for articles in the given office (PostgreSQL/HSQLDB-safe, under 63 chars).
     */
    public String sequenceNameForOffice(UUID officeId) {
        return SEQUENCE_PREFIX + officeId.toString().replace("-", "");
    }

    /**
     * Assigns the next sequence value for the article office, overwriting any client-provided number.
     */
    public void assignNumber(Article article) {
        EditorialOffice office = article.getOffice();
        if (office == null || office.getId() == null) {
            throw new IllegalStateException("Cannot assign article number without an editorial office");
        }
        long next = sequences.createNextValue(
                Sequence.withName(sequenceNameForOffice(office.getId())));
        article.setNumber(next);
    }

    /**
     * Rejects updates that change a stored article number. Called by the entity change listener.
     * Any change of {@code number} on an existing article is rejected; the number is server-assigned.
     */
    public void validateNumberUnchanged(AttributeChanges changes) {
        if (changes.isChanged("number")) {
            Long oldNumber = changes.getOldValue("number");
            throw new CustomValidationException(
                    "Article number cannot be changed (was %d)".formatted(oldNumber));
        }
    }

    /**
     * Assigns {@code number} on create. {@link EntitySavingEvent} is used so the value is set before insert.
     */
    @EventListener
    public void onArticleSaving(EntitySavingEvent<Article> event) {
        if (event.isNewEntity()) {
            assignNumber(event.getEntity());
        }
    }

    /**
     * Blocks changes to {@code number} after the article exists. The event is published before commit.
     */
    @EventListener
    public void onArticleChanged(EntityChangedEvent<Article> event) {
        if (event.getType() != EntityChangedEvent.Type.UPDATED) {
            return;
        }
        validateNumberUnchanged(event.getChanges());
    }
}
