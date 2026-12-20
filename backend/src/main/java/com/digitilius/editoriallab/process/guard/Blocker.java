// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import java.util.UUID;
import org.springframework.lang.Nullable;

public record Blocker(BlockerKind kind, @Nullable UUID id, String title) {}