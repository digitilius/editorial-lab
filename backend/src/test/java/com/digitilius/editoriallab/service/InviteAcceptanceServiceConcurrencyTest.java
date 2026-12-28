// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InviteAcceptanceServiceConcurrencyTest {

    private static final String PASSWORD = "concurrency-pass-99";

    @Autowired
    InviteAcceptanceService inviteAcceptanceService;

    @Autowired
    DataManager dataManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<UUID> officeIds = new CopyOnWriteArrayList<>();
    private final List<Invite> invites = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (UUID officeId : officeIds) {
            jdbcTemplate.update("update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null where ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_CHECK_RUN where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_TEXT_VERSION where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EVENT where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_ARTICLE where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_OFFICE_SETTINGS where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", officeId);
        }
        officeIds.clear();
        for (Invite invite : invites) {
            if (invite.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", invite.getId());
                jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", invite.getId());
            }
        }
        invites.clear();
    }

    @Test
    void onlyOneAcceptSucceedsForSingleUseInvite() throws Exception {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite = dataManager.save(invite);
        invites.add(invite);
        String token = invite.getToken();

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                    var result = inviteAcceptanceService.accept(
                            token,
                            "User" + index,
                            "concurrent-" + index + "-" + System.nanoTime() + "@example.com",
                            PASSWORD);
                    successes.incrementAndGet();
                    officeIds.add(result.officeId());
                } catch (Exception ex) {
                    failures.incrementAndGet();
                }
                return null;
            }));
        }

        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        for (Future<?> future : futures) {
            future.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(threads - 1);

        Invite reloaded = dataManager.load(Invite.class).id(invite.getId()).one();
        assertThat(reloaded.getUsedCount()).isEqualTo(1);
    }
}