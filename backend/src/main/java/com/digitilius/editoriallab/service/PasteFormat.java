// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Format of pasted text when an article is created: plain text (every line is text) or GitHub-flavoured
 * markdown.
 */
public enum PasteFormat {
    PLAIN,
    MARKDOWN
}
