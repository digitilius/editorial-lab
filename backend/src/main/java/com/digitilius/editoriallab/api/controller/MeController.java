// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.MeApi;
import com.digitilius.editoriallab.api.generated.model.Me;
import com.digitilius.editoriallab.api.generated.model.MePatch;
import com.digitilius.editoriallab.api.generated.model.OnboardingPatch;
import com.digitilius.editoriallab.api.service.MeApiService;
import com.digitilius.editoriallab.api.service.OnboardingApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController implements MeApi {

    private final CurrentUserService currentUserService;
    private final MeApiService meApiService;
    private final OnboardingApiService onboardingApiService;

    public MeController(
            CurrentUserService currentUserService,
            MeApiService meApiService,
            OnboardingApiService onboardingApiService) {
        this.currentUserService = currentUserService;
        this.meApiService = meApiService;
        this.onboardingApiService = onboardingApiService;
    }

    @Override
    public Me getMe() {
        return meApiService.getMe(currentUserService.requireUserId());
    }

    @Override
    public Me patchMe(MePatch mePatch) {
        return meApiService.patchMe(currentUserService.requireUserId(), mePatch);
    }

    @Override
    public Me patchMeOnboarding(OnboardingPatch onboardingPatch) {
        return onboardingApiService.patchOnboarding(currentUserService.requireUserId(), onboardingPatch);
    }
}