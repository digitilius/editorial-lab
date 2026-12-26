// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.UUID;

/** Glossary dictionary entry awaiting editor decision (not used for enforcement replacements). */
public record PendingGlossaryEntrySnapshot(
        UUID entryId, String term, String variants, String preferred, String rule) {}