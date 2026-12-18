// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

/** One text-bearing block from the document version ({@code blockText}). */
public record TextBlock(String blockId, String type, String text) {}