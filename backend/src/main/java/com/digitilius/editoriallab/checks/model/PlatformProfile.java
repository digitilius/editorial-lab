// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.UUID;

/** MVP platform stub for checks that need a publication profile. */
public record PlatformProfile(UUID id, String name) {}