// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Import(LlmTracePurgeServiceTest.FixedClockConfig.class)
class LlmTracePurgeServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-03-01T12:00:00Z");

    @Autowired
    DataManager dataManager;

    @Autowired
    LlmTracePurgeService purgeService;

    EditorialOffice office;

    @AfterEach
    void tearDown() {
        if (office != null) {
            dataManager.load(LlmTrace.class)
                    .query("select t from editlab_LlmTrace t where t.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list()
                    .forEach(dataManager::remove);
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(dataManager::remove);
        }
    }

    @Test
    void purgeExpiredRemovesOnlyOldRows() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Purge test office");
        office.setSlug("purge-" + System.nanoTime());
        office = dataManager.save(office);

        OffsetDateTime stale = OffsetDateTime.ofInstant(FIXED_NOW.minus(Duration.ofDays(15)), ZoneOffset.UTC);
        OffsetDateTime fresh = OffsetDateTime.ofInstant(FIXED_NOW.minus(Duration.ofDays(1)), ZoneOffset.UTC);

        saveTrace(stale);
        saveTrace(fresh);

        int removed = purgeService.purgeExpired(FIXED_NOW);
        assertThat(removed).isEqualTo(1);

        long remaining = dataManager.loadValue(
                        "select count(t) from editlab_LlmTrace t where t.office.id = :officeId",
                        Long.class)
                .parameter("officeId", office.getId())
                .one();
        assertThat(remaining).isEqualTo(1);
    }

    private void saveTrace(OffsetDateTime at) {
        LlmTrace trace = dataManager.create(LlmTrace.class);
        trace.setOffice(office);
        trace.setAt(at);
        trace.setRequest("req");
        dataManager.save(trace);
    }

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        }
    }
}