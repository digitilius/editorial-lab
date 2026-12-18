// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.entity.SourceKind;
import java.util.UUID;

/** Source reference attached to a finding draft. */
public record SourceRefDraft(
        SourceKind kind, String url, String title, String snippet, UUID sourceDocumentId) {}