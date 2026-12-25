// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkSubjectType;
import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.Optional;

/**
 * Maps built-in Flowable process definition keys to the kind of work subject they operate on.
 */
public final class ProcessSubjectRegistry {

    private static final Map<String, WorkSubjectType> KNOWN_KEY_SUBJECT = Map.of(
            ArticleCycleProcess.PROCESS_KEY, WorkSubjectType.ARTICLE,
            TranslationCycleProcess.PROCESS_KEY, WorkSubjectType.ARTICLE,
            DigestCycleProcess.PROCESS_KEY, WorkSubjectType.DIGEST,
            GlossaryTermApprovalProcess.PROCESS_KEY, WorkSubjectType.GLOSSARY_ENTRY);

    private ProcessSubjectRegistry() {
    }

    public static Optional<WorkSubjectType> subjectTypeOfProcessKey(@Nullable String processDefinitionKey) {
        if (processDefinitionKey == null || processDefinitionKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(KNOWN_KEY_SUBJECT.get(processDefinitionKey.trim()));
    }
}