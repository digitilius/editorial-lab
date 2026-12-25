// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import io.jmix.core.DataManager;
import io.jmix.core.Messages;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.UUID;

/** Display title for a polymorphic work subject (denormalized on {@code WorkAction}). */
@Service
public class WorkSubjectTitleResolver {

    private static final Locale TITLE_LOCALE = Locale.forLanguageTag("ru");

    private final DataManager dataManager;
    private final Messages messages;

    public WorkSubjectTitleResolver(DataManager dataManager, Messages messages) {
        this.dataManager = dataManager;
        this.messages = messages;
    }

    public String resolve(WorkSubjectType subjectType, UUID subjectId) {
        return switch (subjectType) {
            case ARTICLE -> dataManager.load(Article.class)
                    .id(subjectId)
                    .optional()
                    .map(Article::getTitle)
                    .filter(t -> t != null && !t.isBlank())
                    .orElse(subjectId.toString());
            case GLOSSARY_ENTRY -> dataManager.load(DictionaryEntry.class)
                    .id(subjectId)
                    .optional()
                    .map(entry -> {
                        if (entry.getPreferred() != null && !entry.getPreferred().isBlank()) {
                            return entry.getPreferred();
                        }
                        return entry.getTerm();
                    })
                    .filter(t -> t != null && !t.isBlank())
                    .orElse(subjectId.toString());
            case DIGEST -> messages.getMessage("workSubject.digestTitle", TITLE_LOCALE)
                    + " "
                    + subjectId.toString().substring(0, 8);
        };
    }
}