// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.dto.OfficeSettingsDto;
import com.digitilius.editoriallab.api.service.CurrentUserService;
import com.digitilius.editoriallab.api.service.OfficeSettingsApiService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/offices/{officeId}/settings")
public class OfficeSettingsController {

    private final CurrentUserService currentUserService;
    private final OfficeSettingsApiService officeSettingsApiService;

    public OfficeSettingsController(CurrentUserService currentUserService,
                                      OfficeSettingsApiService officeSettingsApiService) {
        this.currentUserService = currentUserService;
        this.officeSettingsApiService = officeSettingsApiService;
    }

    @GetMapping
    public OfficeSettingsDto getSettings(@PathVariable UUID officeId) {
        return officeSettingsApiService.getSettings(currentUserService.requireUserId(), officeId);
    }

    @PutMapping
    public OfficeSettingsDto putSettings(@PathVariable UUID officeId, @RequestBody OfficeSettingsDto body) {
        return officeSettingsApiService.putSettings(currentUserService.requireUserId(), officeId, body);
    }
}