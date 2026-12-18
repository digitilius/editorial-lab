// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.entity.AnchorStatus;

/** Result of commit-time re-anchoring for one prior anchor row. */
public record ReanchoredAnchor(ResolvedAnchor anchor, AnchorStatus status) {}