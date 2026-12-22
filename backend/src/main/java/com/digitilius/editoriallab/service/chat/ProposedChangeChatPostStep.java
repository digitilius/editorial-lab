// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import io.jmix.core.security.SystemAuthenticator;
import org.springframework.stereotype.Component;

@Component("editlab_ProposedChangeChatPostStep")
public class ProposedChangeChatPostStep implements ChatPostStep {

    private final ChatProposalService chatProposalService;
    private final SystemAuthenticator systemAuthenticator;

    public ProposedChangeChatPostStep(
            ChatProposalService chatProposalService, SystemAuthenticator systemAuthenticator) {
        this.chatProposalService = chatProposalService;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Override
    public void run(ChatPostStepContext ctx) throws Exception {
        systemAuthenticator.withSystem(() -> {
            chatProposalService.runPostStep(ctx);
            return null;
        });
    }
}