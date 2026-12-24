// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.flowui.ViewNavigators;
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
class DictionaryViewsUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    private final List<Dictionary> dictionaries = new ArrayList<>();

    @Test
    void listViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), DictionaryListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(DictionaryListView.class);
    }

    @Test
    void detailViewShowsGridAndExportButtons() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), Dictionary.class)
                .newEntity()
                .withViewClass(DictionaryDetailView.class)
                .navigate();

        DictionaryDetailView detailView = UiTestUtils.getCurrentView();
        JmixButton exportCsvButton = UiTestUtils.getComponent(detailView, "exportCsvButton");
        JmixButton exportXlsxButton = UiTestUtils.getComponent(detailView, "exportXlsxButton");
        assertThat(exportCsvButton).isNotNull();
        assertThat(exportXlsxButton).isNotNull();

        Dictionary entity = detailView.getEditedEntity();
        entity.setName("UI dictionary");
        entity.setKind(DictionaryKind.GLOSSARY);
        detailView.save();

        Dictionary saved = dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.name = :name")
                .parameter("name", "UI dictionary")
                .one();
        dictionaries.add(saved);
    }

    @AfterEach
    void tearDown() {
        dictionaries.forEach(d -> dataManager.load(Dictionary.class).id(d.getId()).optional().ifPresent(dict ->
                dataManager.save(new SaveContext().removing(dict).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        dictionaries.clear();
    }
}