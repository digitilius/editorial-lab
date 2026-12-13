// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import io.jmix.core.DataManager;
import io.jmix.core.entity.EntityValues;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;

/**
 * Removes test fixtures without tripping membership invariants (last active editor rule).
 */
public final class TestMembershipCleanup {

    private TestMembershipCleanup() {
    }

    public static void removeIgnoringMembershipRule(DataManager dataManager, Object entity) {
        if (entity instanceof Article article) {
            Object id = EntityValues.getId(article);
            if (id == null) {
                return;
            }
            dataManager.load(Article.class)
                    .id(id)
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        if (entity instanceof Membership membership) {
            Object id = EntityValues.getId(membership);
            if (id == null) {
                return;
            }
            dataManager.load(Membership.class)
                    .id(id)
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        if (entity instanceof EditorialOffice office) {
            dataManager.load(EditorialOffice.class)
                    .id(office.getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }
}