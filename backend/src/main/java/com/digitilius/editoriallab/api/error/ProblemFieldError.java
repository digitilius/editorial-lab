// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

/**
 * One entry in the contract {@code Problem.errors} array.
 */
public record ProblemFieldError(String pointer, String message) {}