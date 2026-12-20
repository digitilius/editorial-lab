// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmUsage;

import java.time.Duration;

record ModelInvocationResult(String content, LlmUsage usage, String model, Duration callLatency) {}