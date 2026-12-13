// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.service.MembershipService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service("editlab_OfficeAccessService")
public class OfficeAccessService {

    private final MembershipService membershipService;

    public OfficeAccessService(MembershipService membershipService) {
        this.membershipService = membershipService;
    }

    public void requireActiveMembership(UUID userId, UUID officeId) {
        if (!membershipService.isActiveMember(userId, officeId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                    "No active membership in this office");
        }
    }

    public void requireEditor(UUID userId, UUID officeId) {
        try {
            membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
        } catch (AccessDeniedException exception) {
            if (!membershipService.isActiveMember(userId, officeId)) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                        "No active membership in this office");
            }
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ROLE_REQUIRED,
                    "Editor role is required for this action");
        }
    }
}