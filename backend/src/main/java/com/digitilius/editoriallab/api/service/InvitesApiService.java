// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.invite.AcceptInviteRequest;
import com.digitilius.editoriallab.api.invite.AcceptInviteResponse;
import com.digitilius.editoriallab.api.invite.InviteStatusResponse;
import com.digitilius.editoriallab.service.InviteAcceptanceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_InvitesApiService")
public class InvitesApiService {

    private final InviteAcceptanceService inviteAcceptanceService;

    public InvitesApiService(InviteAcceptanceService inviteAcceptanceService) {
        this.inviteAcceptanceService = inviteAcceptanceService;
    }

    @Transactional(readOnly = true)
    public InviteStatusResponse getStatus(String token) {
        return new InviteStatusResponse(inviteAcceptanceService.resolvePublicStatus(token));
    }

    @Transactional
    public AcceptInviteResponse accept(String token, AcceptInviteRequest request) {
        InviteAcceptanceService.AcceptInviteResult result = inviteAcceptanceService.accept(
                token,
                request.name(),
                request.email(),
                request.password());
        return new AcceptInviteResponse(result.username(), result.username());
    }
}