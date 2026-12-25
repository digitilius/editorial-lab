// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkSubjectType;
import org.springframework.lang.Nullable;

import java.util.UUID;

/** Resolved work subject of a process instance ({@code businessKey} holds {@link #subjectId()}). */
public record WorkSubjectRef(
        WorkSubjectType subjectType,
        UUID subjectId,
        UUID officeId,
        @Nullable String businessKey,
        @Nullable String processDefinitionKey) {
}