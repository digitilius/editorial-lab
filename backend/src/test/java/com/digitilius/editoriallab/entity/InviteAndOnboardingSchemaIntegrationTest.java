// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InviteAndOnboardingSchemaIntegrationTest {

    private static final String IDX_UNQ_INVITE_TOKEN = "IDX_UNQ_EDITLAB_INVITE_TOKEN";

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    DataManager dataManager;

    private final List<UUID> inviteIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : inviteIds) {
            jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", id);
        }
        inviteIds.clear();
    }

    @Test
    void liquibaseCreatesInviteTablesAndNullableOnboardingColumns() {
        assertThat(tableExists("EDITLAB_INVITE")).isTrue();
        assertThat(tableExists("EDITLAB_INVITE_REDEMPTION")).isTrue();
        assertThat(indexExists(IDX_UNQ_INVITE_TOKEN)).isTrue();

        assertThat(columnNullable("EDITLAB_INVITE", "ACTIVE")).isTrue();
        assertThat(columnNullable("EDITLAB_EDITORIAL_OFFICE", "WORK_MODE")).isTrue();
        assertThat(columnNullable("EDITLAB_USER", "ONBOARDING_STATE")).isTrue();
        assertThat(columnNullable("EDITLAB_USER", "PREFERRED_START_FLOW")).isTrue();
    }

    @Test
    void inviteActiveNullPersistsAndReadsAsActive() {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setActive(null);
        invite.setToken("schema-test-token-" + UUID.randomUUID());
        invite = dataManager.save(invite);
        inviteIds.add(invite.getId());

        jdbcTemplate.update("update EDITLAB_INVITE set ACTIVE = null where ID = ?", invite.getId());

        Invite reloaded = dataManager.load(Invite.class).id(invite.getId()).one();
        assertThat(reloaded.getActive()).isTrue();
    }

    @Test
    void existingOfficeAndUserKeepNullWorkModeAndOnboarding() {
        jdbcTemplate.query(
                "select WORK_MODE from EDITLAB_EDITORIAL_OFFICE where SLUG = ?",
                rs -> {
                    if (rs.next()) {
                        assertThat(rs.getString(1)).isNull();
                    }
                },
                "editorial-lab");

        jdbcTemplate.query(
                "select ONBOARDING_STATE, PREFERRED_START_FLOW from EDITLAB_USER where USERNAME = ?",
                rs -> {
                    if (rs.next()) {
                        assertThat(rs.getString(1)).isNull();
                        assertThat(rs.getString(2)).isNull();
                    }
                },
                "admin");
    }

    @Test
    void editorialOfficeWorkModeNullPreservesEffectiveTeam() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Work mode null");
        office.setSlug("work-mode-null-" + System.nanoTime());
        office.setWorkMode(null);
        office = dataManager.save(office);

        EditorialOffice reloaded = dataManager.load(EditorialOffice.class).id(office.getId()).one();
        assertThat(reloaded.getWorkMode()).isNull();
        assertThat(reloaded.getEffectiveWorkMode()).isEqualTo(WorkMode.TEAM);

        dataManager.remove(reloaded);
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from INFORMATION_SCHEMA.TABLES where TABLE_NAME = ?",
                Integer.class,
                tableName);
        return count != null && count > 0;
    }

    private boolean indexExists(String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from INFORMATION_SCHEMA.SYSTEM_INDEXINFO where INDEX_NAME = ?",
                Integer.class,
                indexName);
        return count != null && count > 0;
    }

    private boolean columnNullable(String tableName, String columnName) {
        String nullable = jdbcTemplate.queryForObject(
                "select IS_NULLABLE from INFORMATION_SCHEMA.COLUMNS "
                        + "where TABLE_NAME = ? and COLUMN_NAME = ?",
                String.class,
                tableName,
                columnName);
        return "YES".equalsIgnoreCase(nullable);
    }
}