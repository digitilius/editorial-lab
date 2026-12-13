// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.dto.MeDto;
import com.digitilius.editoriallab.api.dto.MePatchDto;
import com.digitilius.editoriallab.api.service.CurrentUserService;
import com.digitilius.editoriallab.api.service.MeApiService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final CurrentUserService currentUserService;
    private final MeApiService meApiService;

    public MeController(CurrentUserService currentUserService, MeApiService meApiService) {
        this.currentUserService = currentUserService;
        this.meApiService = meApiService;
    }

    @GetMapping
    public MeDto getMe() {
        return meApiService.getMe(currentUserService.requireUserId());
    }

    @PatchMapping
    public MeDto patchMe(@RequestBody MePatchDto patch) {
        return meApiService.patchMe(currentUserService.requireUserId(), patch);
    }
}