// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.editorialoffice;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.multiselectcomboboxpicker.JmixMultiSelectComboBoxPicker;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class EditorialOfficeDetailViewStyleguidesUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    private final List<EditorialOffice> offices = new ArrayList<>();

    @Test
    void styleguideAttachmentsPersistOnOfficeSave() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Styleguide attach UI");
        office.setSlug("sg-ui-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setName("Shared attach");
        guide.setContent("persist-me");
        guide = dataManager.save(guide);

        viewNavigators.detailView(UiTestUtils.getCurrentView(), EditorialOffice.class)
                .editEntity(office)
                .withViewClass(EditorialOfficeDetailView.class)
                .navigate();

        EditorialOfficeDetailView detailView = UiTestUtils.getCurrentView();
        @SuppressWarnings("unchecked")
        JmixMultiSelectComboBoxPicker<Styleguide> field =
                (JmixMultiSelectComboBoxPicker<Styleguide>) UiTestUtils.getComponent(detailView, "styleguidesField");
        assertThat(field).isNotNull();

        field.setValue(new LinkedHashSet<>(Set.of(guide)));
        detailView.save();

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("styleguides", FetchPlan.BASE))
                .optional()
                .orElseThrow();
        assertThat(settings.getStyleguides()).extracting(Styleguide::getName).contains("Shared attach");
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(office -> dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(o ->
                dataManager.save(new SaveContext().removing(o).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        offices.clear();
    }
}