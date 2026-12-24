// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.editorialoffice;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.service.UsageMonthlyTotalsService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.vaadin.flow.component.html.NativeLabel;
import com.vaadin.flow.component.tabs.Tab;
import io.jmix.core.DataManager;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.component.tabsheet.JmixTabSheet;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.data.grid.DataGridItems;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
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
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class EditorialOfficeDetailUsageUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    private final List<UsageRecord> usageRecords = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();
    private final List<EditorialOffice> offices = new ArrayList<>();

    private EditorialOffice office;
    private static final BigDecimal EXPECTED_CURRENT_MONTH_COST = new BigDecimal("15.00");

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Usage UI test office");
        office.setSlug("usage-ui-" + System.nanoTime());
        office.setMonthlyLimitRub(new BigDecimal("1000.00"));
        office = dataManager.save(office);
        offices.add(office);

        ModelConnection connection = createModelConnection(office);

        YearMonth currentMonth = YearMonth.now(UsageMonthlyTotalsService.USAGE_REPORT_ZONE);
        OffsetDateTime inCurrentMonth = currentMonth.atDay(15).atStartOfDay()
                .atOffset(ZoneOffset.UTC);
        OffsetDateTime previousMonth = currentMonth.minusMonths(1).atDay(10).atStartOfDay()
                .atOffset(ZoneOffset.UTC);

        createUsageRecord(office, connection, inCurrentMonth, new BigDecimal("10.00"));
        createUsageRecord(office, connection, inCurrentMonth.plusHours(1), new BigDecimal("5.00"));
        createUsageRecord(office, connection, previousMonth, new BigDecimal("99.00"));
    }

    @Test
    void usageTabShowsRecordsTotalsAndPersistsMonthlyLimit() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), EditorialOffice.class)
                .editEntity(office)
                .withViewClass(EditorialOfficeDetailView.class)
                .navigate();

        EditorialOfficeDetailView detailView = UiTestUtils.getCurrentView();

        JmixTabSheet tabs = UiTestUtils.getComponent(detailView, "tabs");
        Tab usageTab = UiTestUtils.getComponent(detailView, "usageTab");
        tabs.setSelectedTab(usageTab);

        DataGrid<UsageRecord> usageRecordsDataGrid =
                UiTestUtils.getComponent(detailView, "usageRecordsDataGrid");
        DataGridItems<UsageRecord> recordItems = usageRecordsDataGrid.getItems();
        assertThat(recordItems).isNotNull();
        assertThat(recordItems.getItems()).hasSizeGreaterThanOrEqualTo(3);

        DataGrid<KeyValueEntity> monthlyTotalsDataGrid =
                UiTestUtils.getComponent(detailView, "monthlyTotalsDataGrid");
        DataGridItems<KeyValueEntity> totalItems = monthlyTotalsDataGrid.getItems();
        assertThat(totalItems).isNotNull();

        String currentMonthKey = YearMonth.now(UsageMonthlyTotalsService.USAGE_REPORT_ZONE).toString();
        KeyValueEntity currentMonthRow = totalItems.getItems().stream()
                .filter(row -> currentMonthKey.equals(row.getValue("month")))
                .findFirst()
                .orElseThrow();
        assertThat(currentMonthRow.<BigDecimal>getValue("costRub"))
                .isEqualByComparingTo(EXPECTED_CURRENT_MONTH_COST);

        NativeLabel currentMonthUsageLabel =
                UiTestUtils.getComponent(detailView, "currentMonthUsageLabel");
        String labelText = currentMonthUsageLabel.getText();
        assertThat(labelText).contains("1000");
        assertThat(labelText).contains(
                EXPECTED_CURRENT_MONTH_COST.setScale(2).toPlainString());

        // Typed value: with the default Russian locale the text "2500.00" is not a valid decimal presentation.
        @SuppressWarnings("unchecked")
        TypedTextField<BigDecimal> limitField =
                (TypedTextField<BigDecimal>) (Object) UiTestUtils.getComponent(detailView, "monthlyLimitRubField");
        limitField.setTypedValue(new BigDecimal("2500.00"));

        JmixButton saveAndCloseButton = UiTestUtils.getComponent(detailView, "saveAndCloseButton");
        saveAndCloseButton.click();

        EditorialOffice reloaded = dataManager.load(EditorialOffice.class).id(office.getId()).one();
        assertThat(reloaded.getMonthlyLimitRub()).isEqualByComparingTo("2500.00");
    }

    @AfterEach
    void tearDown() {
        usageRecords.forEach(record -> dataManager.load(UsageRecord.class).id(record.getId()).optional()
                .ifPresent(dataManager::remove));
        usageRecords.clear();
        modelConnections.forEach(mc -> dataManager.load(ModelConnection.class).id(mc.getId()).optional().ifPresent(dataManager::remove));
        modelConnections.clear();
        offices.forEach(o -> dataManager.load(EditorialOffice.class).id(o.getId()).optional().ifPresent(dataManager::remove));
        offices.clear();
        llmConnections.forEach(this::removeLlmConnection);
        llmConnections.clear();
    }

    private ModelConnection createModelConnection(EditorialOffice office) {
        LlmConnection llmConnection = systemAuthenticator.withSystem(() -> {
            LlmConnection connection = dataManager.create(LlmConnection.class);
            connection.setCode("usage-ui-llm-" + System.nanoTime());
            connection.setName("Usage UI LLM");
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

    private void createUsageRecord(
            EditorialOffice office,
            ModelConnection connection,
            OffsetDateTime at,
            BigDecimal costRub
    ) {
        UsageRecord record = dataManager.create(UsageRecord.class);
        record.setOffice(office);
        record.setConnection(connection);
        record.setOwnKey(false);
        record.setKind(UsageKind.TOKENS);
        record.setInputTokens(1);
        record.setOutputTokens(1);
        record.setSearchCalls(0);
        record.setCostRub(costRub);
        record.setAt(at);
        record.setPurpose(Purpose.CHECK);
        record.setEstimated(false);
        record = dataManager.save(record);
        usageRecords.add(record);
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
}
