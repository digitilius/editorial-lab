// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import org.springframework.stereotype.Component;

import java.util.List;

@Component("editlab_CompositeChatPostStep")
public class CompositeChatPostStep implements ChatPostStep {

    private final List<ChatPostStep> steps;

    public CompositeChatPostStep(
            OutlineChatPostStep outlineChatPostStep, ProposedChangeChatPostStep proposedChangeChatPostStep) {
        this.steps = List.of(outlineChatPostStep, proposedChangeChatPostStep);
    }

    @Override
    public void run(ChatPostStepContext ctx) throws Exception {
        for (ChatPostStep step : steps) {
            step.run(ctx);
        }
    }
}