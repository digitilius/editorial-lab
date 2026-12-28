// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static com.digitilius.editoriallab.service.UsageMonthlyTotalsService.USAGE_REPORT_ZONE;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InvitedOfficeQuotaHookTest {

    @Autowired
    QuotaHook quotaHook;

    @Autowired
    DataManager dataManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<Invite> invites = new ArrayList<>();
    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<UsageRecord> usageRecords = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (UsageRecord record : usageRecords) {
            if (record.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where ID = ?", record.getId());
            }
        }
        usageRecords.clear();
        for (ModelConnection mc : modelConnections) {
            if (mc.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where ID = ?", mc.getId());
            }
        }
        modelConnections.clear();
        for (EditorialOffice office : offices) {
            if (office.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", office.getId());
            }
        }
        offices.clear();
        for (Invite invite : invites) {
            if (invite.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", invite.getId());
            }
        }
        invites.clear();
        for (LlmConnection llm : llmConnections) {
            if (llm.getId() != null) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llm.getId());
            }
        }
        llmConnections.clear();
    }

    @Test
    void invitedOfficeUnderLimitIsAllowed() {
        EditorialOffice office = invitedOffice(new BigDecimal("100.00"));
        addUsage(office, new BigDecimal("50.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }

    @Test
    void invitedOfficeAtLimitIsDenied() {
        EditorialOffice office = invitedOffice(new BigDecimal("100.00"));
        addUsage(office, new BigDecimal("100.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.DENY);
    }

    @Test
    void invitedOfficeOverLimitIsDenied() {
        EditorialOffice office = invitedOffice(new BigDecimal("10.00"));
        addUsage(office, new BigDecimal("15.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.DENY);
    }

    @Test
    void ownKeySpendDoesNotCountTowardInviteLimit() {
        EditorialOffice office = invitedOffice(new BigDecimal("10.00"));
        addUsage(office, new BigDecimal("100.00"), true, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }

    @Test
    void ownKeyRequestIsAlwaysAllowed() {
        EditorialOffice office = invitedOffice(new BigDecimal("10.00"));
        addUsage(office, new BigDecimal("100.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, true)).isEqualTo(QuotaDecision.ALLOW);
    }

    @Test
    void nonInvitedOfficeOverLimitIsAllowed() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Regular office");
        office.setSlug("quota-regular-" + System.nanoTime());
        office.setMonthlyLimitRub(new BigDecimal("5.00"));
        office = dataManager.save(office);
        offices.add(office);

        addUsage(office, new BigDecimal("100.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }

    @Test
    void invitedOfficeWithNullLimitIsAllowed() {
        Invite invite = createInvite();
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("No limit invited");
        office.setSlug("quota-null-limit-" + System.nanoTime());
        office.setCreatedFromInvite(invite);
        office.setMonthlyLimitRub(null);
        office = dataManager.save(office);
        offices.add(office);

        addUsage(office, new BigDecimal("999.00"), false, currentMonth());

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }

    @Test
    void usageInPreviousMonthIsIgnored() {
        EditorialOffice office = invitedOffice(new BigDecimal("10.00"));
        YearMonth prev = YearMonth.now(USAGE_REPORT_ZONE).minusMonths(1);
        OffsetDateTime at = prev.atDay(15).atStartOfDay(USAGE_REPORT_ZONE).toOffsetDateTime();
        addUsage(office, new BigDecimal("100.00"), false, at);

        assertThat(quotaHook.canSpend(office.getId(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }

    private EditorialOffice invitedOffice(BigDecimal limit) {
        Invite invite = createInvite();
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Invited quota office");
        office.setSlug("quota-invited-" + System.nanoTime());
        office.setCreatedFromInvite(invite);
        office.setMonthlyLimitRub(limit);
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Invite createInvite() {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite = dataManager.save(invite);
        invites.add(invite);
        return invite;
    }

    private void addUsage(EditorialOffice office, BigDecimal costRub, boolean ownKey, OffsetDateTime at) {
        ModelConnection connection = createModelConnection(office);
        UsageRecord record = dataManager.create(UsageRecord.class);
        record.setOffice(office);
        record.setConnection(connection);
        record.setAt(at);
        record.setCostRub(costRub);
        record.setOwnKey(ownKey);
        record.setKind(UsageKind.TOKENS);
        record.setPurpose(Purpose.CHECK);
        record.setInputTokens(1);
        record.setOutputTokens(1);
        record.setSearchCalls(0);
        record.setEstimated(false);
        record = dataManager.save(record);
        usageRecords.add(record);
    }

    private ModelConnection createModelConnection(EditorialOffice office) {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode("quota-llm-" + System.nanoTime());
        llm.setName("Quota test");
        llm.setEnabled(true);
        llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setApiKey("sk-quota-test");
        llm.setChatModel("gpt-4o-mini");
        llm = dataManager.save(llm);
        llmConnections.add(llm);

        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(true);
        mc = dataManager.save(mc);
        modelConnections.add(mc);
        return mc;
    }

    private static OffsetDateTime currentMonth() {
        return YearMonth.now(USAGE_REPORT_ZONE).atDay(10).atStartOfDay(USAGE_REPORT_ZONE).toOffsetDateTime();
    }
}