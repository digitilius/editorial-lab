// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.User;
import io.jmix.core.DataManager;
import io.jmix.core.security.CurrentAuthentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service("editlab_CurrentUserService")
public class CurrentUserService {

    private final CurrentAuthentication currentAuthentication;
    private final DataManager dataManager;

    public CurrentUserService(CurrentAuthentication currentAuthentication, DataManager dataManager) {
        this.currentAuthentication = currentAuthentication;
        this.dataManager = dataManager;
    }

    @Transactional(readOnly = true)
    public User requireUser() {
        UUID userId = requireUserId();
        return dataManager.load(User.class).id(userId).one();
    }

    @Transactional(readOnly = true)
    public UUID requireUserId() {
        return findUserId().orElseThrow(NotAuthenticatedException::new);
    }

    @Transactional(readOnly = true)
    public Optional<UUID> findUserId() {
        UserDetails userDetails = currentAuthentication.getUser();
        if (!(userDetails instanceof User user) || user.getId() == null) {
            return Optional.empty();
        }
        return Optional.of(user.getId());
    }
}