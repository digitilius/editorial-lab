// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.styleguide;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.textarea.JmixTextArea;
import io.jmix.flowui.kit.component.button.JmixButton;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class StyleguideViewsUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    private final List<Styleguide> styleguides = new ArrayList<>();

    @Test
    void listViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), StyleguideListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(StyleguideListView.class);
    }

    @Test
    void detailViewShowsContentFieldAndExportButton() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), Styleguide.class)
                .newEntity()
                .withViewClass(StyleguideDetailView.class)
                .navigate();

        StyleguideDetailView detailView = UiTestUtils.getCurrentView();
        JmixTextArea contentField = UiTestUtils.getComponent(detailView, "contentField");
        JmixButton exportButton = UiTestUtils.getComponent(detailView, "exportButton");
        assertThat(contentField).isNotNull();
        assertThat(exportButton).isNotNull();

        Styleguide entity = detailView.getEditedEntity();
        entity.setName("UI guide");
        entity.setContent("imported-markdown");
        detailView.save();

        Styleguide saved = dataManager.load(Styleguide.class)
                .query("select sg from editlab_Styleguide sg where sg.name = :name")
                .parameter("name", "UI guide")
                .one();
        styleguides.add(saved);
        assertThat(saved.getContent()).isEqualTo("imported-markdown");
    }

    @AfterEach
    void tearDown() {
        styleguides.forEach(sg -> dataManager.load(Styleguide.class).id(sg.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext().removing(loaded).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        styleguides.clear();
    }
}