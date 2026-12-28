// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.invite.AcceptInviteRequest;
import com.digitilius.editoriallab.api.invite.AcceptInviteResponse;
import com.digitilius.editoriallab.api.invite.InviteStatusResponse;
import com.digitilius.editoriallab.api.service.InvitesApiService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/invites")
public class InvitesController {

    private final InvitesApiService invitesApiService;

    public InvitesController(InvitesApiService invitesApiService) {
        this.invitesApiService = invitesApiService;
    }

    @GetMapping("/{token}")
    public ResponseEntity<InviteStatusResponse> getStatus(@PathVariable String token) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(invitesApiService.getStatus(token));
    }

    @PostMapping("/{token}/accept")
    public ResponseEntity<AcceptInviteResponse> accept(@PathVariable String token,
                                                       @Valid @RequestBody AcceptInviteRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invitesApiService.accept(token, body));
    }
}