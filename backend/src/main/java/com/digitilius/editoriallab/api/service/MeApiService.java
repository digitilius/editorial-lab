// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.dto.MeDto;
import com.digitilius.editoriallab.api.dto.MePatchDto;
import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.mapper.MeMapper;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service("editlab_MeApiService")
public class MeApiService {

    private static final int MIN_PASSWORD_LENGTH = 10;

    private final DataManager dataManager;
    private final MeMapper meMapper;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;

    public MeApiService(DataManager dataManager,
                        MeMapper meMapper,
                        MembershipService membershipService,
                        PasswordEncoder passwordEncoder) {
        this.dataManager = dataManager;
        this.meMapper = meMapper;
        this.membershipService = membershipService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public MeDto getMe(UUID userId) {
        User user = dataManager.load(User.class).id(userId).one();
        List<Membership> memberships = loadMemberships(userId);
        return meMapper.toDto(user, memberships);
    }

    @Transactional
    public MeDto patchMe(UUID userId, MePatchDto patch) {
        validatePatch(patch);

        User user = dataManager.load(User.class).id(userId).one();

        if (patch.firstName() != null) {
            user.setFirstName(patch.firstName());
        }
        if (patch.lastName() != null) {
            user.setLastName(patch.lastName());
        }
        if (patch.newPassword() != null) {
            if (!passwordEncoder.matches(patch.currentPassword(), user.getPassword())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "Current password is incorrect");
            }
            user.setPassword(passwordEncoder.encode(patch.newPassword()));
        }
        if (patch.defaultOffice() != null) {
            if (!membershipService.isActiveMember(userId, patch.defaultOffice())) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                        "Default office requires an active membership");
            }
            EditorialOffice office = dataManager.load(EditorialOffice.class).id(patch.defaultOffice()).one();
            user.setDefaultOffice(office);
        }

        user = dataManager.save(user);
        return meMapper.toDto(user, loadMemberships(userId));
    }

    private List<Membership> loadMemberships(UUID userId) {
        return dataManager.load(Membership.class)
                .query("select m from editlab_Membership m "
                        + "join fetch m.office "
                        + "where m.user.id = :userId")
                .parameter("userId", userId)
                .list();
    }

    private void validatePatch(MePatchDto patch) {
        boolean hasNewPassword = patch.newPassword() != null;
        boolean hasCurrentPassword = patch.currentPassword() != null;
        if (hasNewPassword != hasCurrentPassword) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "currentPassword and newPassword must be provided together");
        }
        if (hasNewPassword && patch.newPassword().length() < MIN_PASSWORD_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "newPassword must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
    }
}