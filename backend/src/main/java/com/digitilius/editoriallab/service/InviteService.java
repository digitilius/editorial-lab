// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.ModelConnection;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.FetchPlan;
import io.jmix.core.event.EntitySavingEvent;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

@Service("editlab_InviteService")
public class InviteService {

    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final DataManager dataManager;
    private final EntityStates entityStates;
    private final String publicBaseUrl;

    public InviteService(DataManager dataManager,
                         EntityStates entityStates,
                         @Value("${editorial.onboarding.public-base-url}") String publicBaseUrl) {
        this.dataManager = dataManager;
        this.entityStates = entityStates;
        this.publicBaseUrl = stripTrailingSlash(publicBaseUrl);
    }

    public String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String buildInviteLink(String token) {
        if (token == null || token.isBlank()) {
            return "";
        }
        return publicBaseUrl + "/invite/" + token;
    }

    public void validateModelConnection(ModelConnection modelConnection) {
        if (modelConnection == null) {
            return;
        }
        ModelConnection loaded = reloadIfAssociationStateNeeded(modelConnection);
        if (loaded.getOffice() != null || !Boolean.TRUE.equals(loaded.getActive())) {
            throw new CustomValidationException(
                    "Подключение к модели должно быть платформенным (без редакции) и активным");
        }
    }

    @EventListener
    public void onInviteSaving(EntitySavingEvent<Invite> event) {
        Invite invite = event.getEntity();
        if (event.isNewEntity()) {
            if (invite.getToken() == null || invite.getToken().isBlank()) {
                invite.setToken(generateToken());
            }
        } else {
            UUID id = invite.getId();
            if (id != null) {
                Invite persisted = dataManager.load(Invite.class)
                        .id(id)
                        .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                                .add("modelConnection", FetchPlan.BASE))
                        .one();
                if (!Objects.equals(persisted.getToken(), invite.getToken())) {
                    throw new CustomValidationException("Токен приглашения нельзя изменять");
                }
                UUID persistedMcId = persisted.getModelConnection() == null
                        ? null
                        : persisted.getModelConnection().getId();
                UUID currentMcId = invite.getModelConnection() == null
                        ? null
                        : invite.getModelConnection().getId();
                if (!Objects.equals(persistedMcId, currentMcId)) {
                    validateModelConnection(invite.getModelConnection());
                }
            }
        }
        if (event.isNewEntity()) {
            validateModelConnection(invite.getModelConnection());
        }
    }

    private ModelConnection reloadIfAssociationStateNeeded(ModelConnection modelConnection) {
        ModelConnection mc = modelConnection;
        if (!entityStates.isLoaded(mc, "office") || !entityStates.isLoaded(mc, "active")) {
            UUID id = mc.getId();
            if (id == null) {
                return mc;
            }
            mc = dataManager.load(ModelConnection.class)
                    .id(id)
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .one();
        }
        return mc;
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}