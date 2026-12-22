// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class AgentIdentityServiceTest {

    @Autowired
    AgentIdentityService agentIdentityService;

    @Autowired
    DataManager dataManager;

    @Autowired
    PasswordEncoder passwordEncoder;

    private final List<EditorialOffice> offices = new ArrayList<>();

    @Test
    void ensureAgentTwiceReturnsSameMembership() {
        EditorialOffice office = createOffice("agent-idempotent-" + System.nanoTime());

        Membership first = agentIdentityService.ensureAgent(office.getId());
        Membership second = agentIdentityService.ensureAgent(office.getId());

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(countAgentUsers(office.getId())).isEqualTo(1);
        assertThat(first.getUser().getKind()).isEqualTo(UserKind.AGENT);
        assertThat(first.getRole()).isEqualTo(MembershipRole.AUTHOR);
        assertThat(first.getActive()).isTrue();
    }

    @Test
    void agentUsernameFollowsOfficeSlug() {
        EditorialOffice office = createOffice("writer-office-" + System.nanoTime());

        Membership membership = agentIdentityService.ensureAgent(office.getId());

        assertThat(membership.getUser().getUsername()).isEqualTo(AgentIdentityService.agentUsername(office));
        assertThat(membership.getUser().getEmail()).isEqualTo(AgentIdentityService.agentEmail(office));
    }

    @Test
    void concurrentEnsureAgentCreatesSingleMembership() throws Exception {
        EditorialOffice office = createOffice("agent-race-" + System.nanoTime());
        int threadCount = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Membership>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return agentIdentityService.ensureAgent(office.getId());
                }));
            }
            ready.await();
            start.countDown();

            List<UUID> membershipIds = new ArrayList<>();
            for (Future<Membership> future : futures) {
                membershipIds.add(future.get().getId());
            }
            assertThat(membershipIds).containsOnly(membershipIds.getFirst());
            assertThat(countAgentUsers(office.getId())).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void agentPasswordIsNotGuessable() {
        EditorialOffice office = createOffice("agent-pass-" + System.nanoTime());
        User agent = agentIdentityService.ensureAgent(office.getId()).getUser();
        assertThat(passwordEncoder.matches("definitely-not-the-password", agent.getPassword())).isFalse();
    }

    private EditorialOffice createOffice(String slug) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Test office " + slug);
        office.setSlug(slug);
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private long countAgentUsers(UUID officeId) {
        return dataManager.loadValue(
                        "select count(m) from editlab_Membership m "
                                + "where m.office.id = :officeId and m.user.kind = :kind",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("kind", UserKind.AGENT.getId())
                .one();
    }

    @AfterEach
    void tearDown() {
        for (EditorialOffice office : offices) {
            dataManager.load(Membership.class)
                    .query("select m from editlab_Membership m where m.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list()
                    .forEach(m -> {
                        User user = m.getUser();
                        dataManager.remove(m);
                        if (user != null && user.getKind() == UserKind.AGENT) {
                            dataManager.remove(user);
                        }
                    });
            dataManager.remove(office);
        }
        offices.clear();
    }
}