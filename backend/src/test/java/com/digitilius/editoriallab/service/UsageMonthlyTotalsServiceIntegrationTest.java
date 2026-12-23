// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.core.querycondition.LogicalCondition;
import io.jmix.core.querycondition.PropertyCondition;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class UsageMonthlyTotalsServiceIntegrationTest {

    @Autowired
    UsageMonthlyTotalsService usageMonthlyTotalsService;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();
    private final List<UsageRecord> usageRecords = new ArrayList<>();

    private EditorialOffice officeA;
    private EditorialOffice officeB;

    @BeforeEach
    void setUp() {
        officeA = createOffice("Usage totals office A");
        officeB = createOffice("Usage totals office B");

        ModelConnection connectionA = createModelConnection(officeA);
        ModelConnection connectionB = createModelConnection(officeB);

        usageRecords.add(createUsageRecord(officeA, connectionA,
                OffsetDateTime.parse("2026-01-10T12:00:00Z"), false,
                10, 1, 2, new BigDecimal("1.00")));
        usageRecords.add(createUsageRecord(officeA, connectionA,
                OffsetDateTime.parse("2026-02-10T12:00:00Z"), true,
                20, 3, 0, new BigDecimal("2.50")));
        usageRecords.add(createUsageRecord(officeA, connectionA,
                OffsetDateTime.parse("2026-01-31T22:30:00Z"), true,
                5, 1, 0, new BigDecimal("0.50")));
        usageRecords.add(createUsageRecord(officeB, connectionB,
                OffsetDateTime.parse("2026-01-05T12:00:00Z"), false,
                100, 0, 1, new BigDecimal("10.00")));
    }

    @Test
    void aggregatesByOfficeAndMonthInMoscowTimeZone() {
        var result = usageMonthlyTotalsService.computeMonthlyTotals(
                PropertyCondition.equal("office.id", officeA.getId()));

        assertThat(result.truncated()).isFalse();
        assertThat(result.rows()).hasSize(2);

        KeyValueEntity january = findRow(result.rows(), officeA.getName(), "2026-01");
        assertThat(january.<Long>getValue("recordCount")).isEqualTo(1L);
        assertThat(january.<Long>getValue("inputTokens")).isEqualTo(10L);
        assertThat(january.<BigDecimal>getValue("costRub")).isEqualByComparingTo("1.00");
        assertThat(january.<BigDecimal>getValue("costRubOwnKey")).isEqualByComparingTo("0");

        KeyValueEntity february = findRow(result.rows(), officeA.getName(), "2026-02");
        assertThat(february.<Long>getValue("recordCount")).isEqualTo(2L);
        assertThat(february.<Long>getValue("inputTokens")).isEqualTo(25L);
        assertThat(february.<BigDecimal>getValue("costRub")).isEqualByComparingTo("3.00");
        assertThat(february.<BigDecimal>getValue("costRubOwnKey")).isEqualByComparingTo("3.00");
    }

    @Test
    void excludesOtherOfficesWhenFiltered() {
        var result = usageMonthlyTotalsService.computeMonthlyTotals(
                PropertyCondition.equal("office.id", officeA.getId()));

        assertThat(result.rows())
                .extracting(row -> (String) row.getValue("officeName"))
                .containsOnly(officeA.getName());
    }

    @Test
    void filtersByDateRangeForSingleMonth() {
        LogicalCondition condition = LogicalCondition.and(
                PropertyCondition.equal("office.id", officeA.getId()),
                PropertyCondition.greaterOrEqual("at", OffsetDateTime.parse("2026-02-01T00:00:00Z")),
                PropertyCondition.less("at", OffsetDateTime.parse("2026-03-01T00:00:00Z"))
        );

        var result = usageMonthlyTotalsService.computeMonthlyTotals(condition);

        assertThat(result.rows()).hasSize(1);
        KeyValueEntity february = result.rows().getFirst();
        assertThat((String) february.getValue("month")).isEqualTo("2026-02");
        assertThat(february.<Long>getValue("recordCount")).isEqualTo(1L);
    }

    @Test
    void aggregatesAllOfficesWithoutCondition() {
        var result = usageMonthlyTotalsService.computeMonthlyTotals(null);

        assertThat(result.rows())
                .extracting(row -> row.getValue("officeName") + ":" + row.getValue("month"))
                .contains(
                        officeA.getName() + ":2026-02",
                        officeA.getName() + ":2026-01",
                        officeB.getName() + ":2026-01"
                );
    }

    @AfterEach
    void tearDown() {
        usageRecords.forEach(record -> dataManager.load(UsageRecord.class).id(record.getId()).optional()
                .ifPresent(dataManager::remove));
        usageRecords.clear();
        modelConnections.forEach(dataManager::remove);
        modelConnections.clear();
        offices.forEach(dataManager::remove);
        offices.clear();
        llmConnections.forEach(this::removeLlmConnection);
        llmConnections.clear();
    }

    private EditorialOffice createOffice(String name) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug("usage-totals-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private ModelConnection createModelConnection(EditorialOffice office) {
        LlmConnection llmConnection = systemAuthenticator.withSystem(() -> {
            LlmConnection connection = dataManager.create(LlmConnection.class);
            connection.setCode("usage-llm-" + System.nanoTime());
            connection.setName("Usage LLM");
            connection.setEnabled(true);
            connection.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            connection.setPurpose(LlmConnectionPurpose.CHAT);
            connection.setApiKey("sk-test-key-not-real");
            connection.setChatModel("gpt-4o-mini");
            return dataManager.save(connection);
        });
        llmConnections.add(llmConnection);

        ModelConnection modelConnection = dataManager.create(ModelConnection.class);
        modelConnection.setOffice(office);
        modelConnection.setLlmConnection(llmConnection);
        modelConnection.setActive(true);
        modelConnection = dataManager.save(modelConnection);
        modelConnections.add(modelConnection);
        return modelConnection;
    }

    private UsageRecord createUsageRecord(
            EditorialOffice office,
            ModelConnection connection,
            OffsetDateTime at,
            boolean ownKey,
            int inputTokens,
            int outputTokens,
            int searchCalls,
            BigDecimal costRub
    ) {
        UsageRecord record = dataManager.create(UsageRecord.class);
        record.setOffice(office);
        record.setConnection(connection);
        record.setOwnKey(ownKey);
        record.setKind(UsageKind.TOKENS);
        record.setInputTokens(inputTokens);
        record.setOutputTokens(outputTokens);
        record.setSearchCalls(searchCalls);
        record.setCostRub(costRub);
        record.setAt(at);
        record.setPurpose(Purpose.CHECK);
        record.setEstimated(false);
        record = dataManager.save(record);
        usageRecords.add(record);
        return record;
    }

    private void removeLlmConnection(LlmConnection connection) {
        if (connection.getId() == null) {
            return;
        }
        systemAuthenticator.withSystem(() -> {
            dataManager.load(LlmConnection.class).id(connection.getId()).optional()
                    .ifPresent(dataManager::remove);
            return null;
        });
    }

    private static KeyValueEntity findRow(List<KeyValueEntity> rows, String officeName, String month) {
        return rows.stream()
                .filter(row -> officeName.equals(row.getValue("officeName"))
                        && month.equals(row.getValue("month")))
                .findFirst()
                .orElseThrow();
    }
}
