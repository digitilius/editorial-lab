// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Me;
import com.digitilius.editoriallab.api.generated.model.MePatch;
import com.digitilius.editoriallab.api.mapper.MeMapper;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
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
    public Me getMe(UUID userId) {
        User user = dataManager.load(User.class).id(userId).one();
        List<Membership> memberships = loadMemberships(userId);
        return meMapper.toMe(user, memberships);
    }

    @Transactional
    public Me patchMe(UUID userId, MePatch patch) {
        validatePatch(patch);

        User user = dataManager.load(User.class).id(userId).one();

        if (patch.getFirstName() != null) {
            user.setFirstName(patch.getFirstName());
        }
        if (patch.getLastName() != null) {
            user.setLastName(patch.getLastName());
        }
        if (patch.getNewPassword() != null) {
            if (!passwordEncoder.matches(patch.getCurrentPassword(), user.getPassword())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "Current password is incorrect");
            }
            user.setPassword(passwordEncoder.encode(patch.getNewPassword()));
        }
        if (patch.getDefaultOffice() != null) {
            if (!membershipService.isActiveMember(userId, patch.getDefaultOffice())) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                        "Default office requires an active membership");
            }
            EditorialOffice office = dataManager.load(EditorialOffice.class).id(patch.getDefaultOffice()).one();
            user.setDefaultOffice(office);
        }

        user = dataManager.save(user);
        return meMapper.toMe(user, loadMemberships(userId));
    }

    private List<Membership> loadMemberships(UUID userId) {
        return dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.user.id = :userId")
                .parameter("userId", userId)
                .fetchPlan(fp -> fp
                        .addFetchPlan(FetchPlan.BASE)
                        .add("office", officeFp -> officeFp
                                .addFetchPlan(FetchPlan.BASE)
                                .add("demoArticle", FetchPlan.INSTANCE_NAME)))
                .list();
    }

    private void validatePatch(MePatch patch) {
        boolean hasNewPassword = patch.getNewPassword() != null;
        boolean hasCurrentPassword = patch.getCurrentPassword() != null;
        if (hasNewPassword != hasCurrentPassword) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "currentPassword and newPassword must be provided together");
        }
        if (hasNewPassword && patch.getNewPassword().length() < MIN_PASSWORD_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "newPassword must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
    }
}