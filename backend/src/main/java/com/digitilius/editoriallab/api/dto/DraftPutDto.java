// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import tools.jackson.databind.JsonNode;

public record DraftPutDto(int revision, JsonNode doc) {}