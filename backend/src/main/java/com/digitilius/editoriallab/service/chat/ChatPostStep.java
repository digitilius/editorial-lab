// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

public interface ChatPostStep {

    void run(ChatPostStepContext ctx) throws Exception;
}