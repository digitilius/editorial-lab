// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.view.editorialoffice.EditorialOfficeListView;
import com.digitilius.editoriallab.view.llmtrace.LlmTraceDetailView;
import com.digitilius.editoriallab.view.llmtrace.LlmTraceListView;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression: these admin views used to declare a {@code <messageBundle/>} facet, which Jmix 3.1 has no
 * loader for, so opening them failed.
 */
@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class LegacyAdminViewsOpenUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Test
    void officeListViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), EditorialOfficeListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(EditorialOfficeListView.class);
    }

    @Test
    void llmTraceListViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), LlmTraceListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(LlmTraceListView.class);
    }

    @Test
    void llmTraceDetailViewOpens() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), LlmTrace.class)
                .withViewClass(LlmTraceDetailView.class)
                .newEntity()
                .navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(LlmTraceDetailView.class);
    }

}
