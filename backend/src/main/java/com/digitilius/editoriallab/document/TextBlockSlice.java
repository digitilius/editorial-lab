// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

/** One text block slice from a committed document walk (document package; not checks SPI). */
public record TextBlockSlice(String blockId, String type, String text) {}