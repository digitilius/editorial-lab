// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.generated.api.ChecksApi;
import com.digitilius.editoriallab.api.generated.model.CheckRun;
import com.digitilius.editoriallab.api.generated.model.RunRequest;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class NotImplementedChecksController implements ChecksApi {

    @Override
    public List<CheckRun> getPassport(UUID id) {
        throw new OperationNotImplementedException("getPassport");
    }

    @Override
    public CheckRun getRun(UUID id) {
        throw new OperationNotImplementedException("getRun");
    }

    @Override
    public List<CheckRun> startRuns(UUID id, RunRequest runRequest) {
        throw new OperationNotImplementedException("startRuns");
    }
}