// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Me;
import com.digitilius.editoriallab.api.generated.model.OnboardingPatch;
import com.digitilius.editoriallab.api.generated.model.WorkMode;
import com.digitilius.editoriallab.api.mapper.MeMapper;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OnboardingState;
import com.digitilius.editoriallab.entity.StartFlow;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service("editlab_OnboardingApiService")
public class OnboardingApiService {

    private final DataManager dataManager;
    private final MeMapper meMapper;
    private final MembershipService membershipService;

    public OnboardingApiService(
            DataManager dataManager,
            MeMapper meMapper,
            MembershipService membershipService) {
        this.dataManager = dataManager;
        this.meMapper = meMapper;
        this.membershipService = membershipService;
    }

    @Transactional
    public Me patchOnboarding(UUID userId, OnboardingPatch patch) {
        validatePatch(patch);

        User user = dataManager.load(User.class).id(userId).one();
        OnboardingState newState = toEntityOnboardingState(patch.getState());

        if (isIdempotent(user, patch, newState)) {
            return meMapper.toMe(user, loadMemberships(userId));
        }

        user.setOnboardingState(newState);
        if (patch.getPreferredStartFlow() != null) {
            user.setPreferredStartFlow(toEntityStartFlow(patch.getPreferredStartFlow()));
        }

        user = dataManager.save(user);

        if (patch.getWorkMode() != null) {
            applyOptionalWorkMode(userId, user, toEntityWorkMode(patch.getWorkMode()));
        }

        return meMapper.toMe(user, loadMemberships(userId));
    }

    private void applyOptionalWorkMode(UUID userId, User user, com.digitilius.editoriallab.entity.WorkMode workMode) {
        EditorialOffice defaultOffice = user.getDefaultOffice();
        if (defaultOffice == null || defaultOffice.getId() == null) {
            return;
        }
        UUID officeId = defaultOffice.getId();
        if (!membershipService.isActiveMember(userId, officeId)) {
            return;
        }
        if (membershipService.findRole(userId, officeId).orElse(null) != MembershipRole.EDITOR) {
            return;
        }
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        office.setWorkMode(workMode);
        dataManager.save(office);
    }

    private boolean isIdempotent(User user, OnboardingPatch patch, OnboardingState newState) {
        OnboardingState current = user.getOnboardingState();
        if (current == null) {
            return false;
        }
        if (current != newState) {
            return false;
        }
        if (current != OnboardingState.DONE && current != OnboardingState.SKIPPED) {
            return false;
        }
        if (patch.getPreferredStartFlow() != null) {
            StartFlow requested = toEntityStartFlow(patch.getPreferredStartFlow());
            if (!Objects.equals(user.getPreferredStartFlow(), requested)) {
                return false;
            }
        }
        if (patch.getWorkMode() != null) {
            EditorialOffice defaultOffice = user.getDefaultOffice();
            if (defaultOffice == null) {
                return true;
            }
            com.digitilius.editoriallab.entity.WorkMode requested = toEntityWorkMode(patch.getWorkMode());
            EditorialOffice office = dataManager.load(EditorialOffice.class).id(defaultOffice.getId()).one();
            if (!Objects.equals(office.getWorkMode(), requested)) {
                return false;
            }
        }
        return true;
    }

    private static void validatePatch(OnboardingPatch patch) {
        if (patch == null || patch.getState() == null) {
            throw validation("state is required");
        }
        if (patch.getState() == com.digitilius.editoriallab.api.generated.model.OnboardingState.PENDING) {
            throw validation("state must be DONE or SKIPPED");
        }
        if (patch.getState() != com.digitilius.editoriallab.api.generated.model.OnboardingState.DONE
                && patch.getState() != com.digitilius.editoriallab.api.generated.model.OnboardingState.SKIPPED) {
            throw validation("state must be DONE or SKIPPED");
        }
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

    private static OnboardingState toEntityOnboardingState(
            com.digitilius.editoriallab.api.generated.model.OnboardingState state) {
        return OnboardingState.fromId(state.getValue());
    }

    private static StartFlow toEntityStartFlow(com.digitilius.editoriallab.api.generated.model.StartFlow flow) {
        return StartFlow.fromId(flow.getValue());
    }

    private static com.digitilius.editoriallab.entity.WorkMode toEntityWorkMode(WorkMode mode) {
        return com.digitilius.editoriallab.entity.WorkMode.fromId(mode.getValue());
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}