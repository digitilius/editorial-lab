// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.generated.api.ProcessApi;
import com.digitilius.editoriallab.api.generated.model.ActionPanel;
import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.PanelAction;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class NotImplementedProcessController implements ProcessApi {

    @Override
    public ActionPanel doAction(UUID id, PanelAction action, ActionRequest actionRequest) {
        throw new OperationNotImplementedException("doAction");
    }

    @Override
    public ActionPanel getPanel(UUID id) {
        throw new OperationNotImplementedException("getPanel");
    }
}