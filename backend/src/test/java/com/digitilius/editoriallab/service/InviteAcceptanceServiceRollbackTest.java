// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InviteAcceptanceServiceRollbackTest {

    private static final String PASSWORD = "rollback-pass-12345";

    @Autowired
    InviteAcceptanceService inviteAcceptanceService;

    @Autowired
    DataManager dataManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    VersionService versionService;

    private UUID inviteId;

    @AfterEach
    void tearDown() {
        if (inviteId != null) {
            jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", inviteId);
        }
    }

    @Test
    void failureDuringVersionCommitRollsBackProvisioning() {
        when(versionService.commitFirstVersionAsHuman(any(UUID.class), any(UUID.class)))
                .thenThrow(new RuntimeException("simulated version failure"));

        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite = dataManager.save(invite);
        inviteId = invite.getId();

        String email = "rollback-" + System.nanoTime() + "@example.com";
        String token = invite.getToken();

        assertThatThrownBy(() -> inviteAcceptanceService.accept(token, "Rollback", email, PASSWORD))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("simulated version failure");

        Invite reloaded = dataManager.load(Invite.class).id(invite.getId()).one();
        assertThat(reloaded.getUsedCount()).isZero();

        assertThat(dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", email)
                .optional()).isEmpty();
    }
}