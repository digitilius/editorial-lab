// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.GlossaryApi;
import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.GlossaryActionPanel;
import com.digitilius.editoriallab.api.generated.model.GlossaryPanelAction;
import com.digitilius.editoriallab.process.GlossaryEntryActionService;
import com.digitilius.editoriallab.security.CurrentUserService;
import java.util.UUID;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GlossaryEntriesController implements GlossaryApi {

    private final CurrentUserService currentUserService;
    private final GlossaryEntryActionService glossaryEntryActionService;

    public GlossaryEntriesController(CurrentUserService currentUserService,
                                     GlossaryEntryActionService glossaryEntryActionService) {
        this.currentUserService = currentUserService;
        this.glossaryEntryActionService = glossaryEntryActionService;
    }

    @Override
    public GlossaryActionPanel doGlossaryEntryAction(UUID entryId, GlossaryPanelAction action, ActionRequest body) {
        return glossaryEntryActionService.perform(
                entryId, action, body, currentUserService.requireUserId());
    }
}
