// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.prompt;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.Action;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptDetailViewUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<Prompt> prompts = new ArrayList<>();

    @Test
    void promptListViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), PromptListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(PromptListView.class);
    }

    @Test
    void promptDetailViewShowsCompareAndUsageButtons() {
        Prompt prompt = createPromptWithVersions();

        viewNavigators.detailView(UiTestUtils.getCurrentView(), Prompt.class)
                .editEntity(prompt)
                .withViewClass(PromptDetailView.class)
                .navigate();

        PromptDetailView detailView = UiTestUtils.getCurrentView();
        assertThat(detailView).isNotNull();

        JmixButton compareVersionsButton = UiTestUtils.getComponent(detailView, "compareVersionsButton");
        JmixButton usageButton = UiTestUtils.getComponent(detailView, "usageButton");
        assertThat(compareVersionsButton).isNotNull();
        assertThat(usageButton).isNotNull();
    }

    @Test
    void compareVersionsActionRunsWithoutException() {
        Prompt prompt = createPromptWithVersions();

        viewNavigators.detailView(UiTestUtils.getCurrentView(), Prompt.class)
                .editEntity(prompt)
                .withViewClass(PromptDetailView.class)
                .navigate();

        PromptDetailView detailView = UiTestUtils.getCurrentView();
        DataGrid<PromptVersion> versionsDataGrid = UiTestUtils.getComponent(detailView, "versionsDataGrid");
        List<PromptVersion> versions = new ArrayList<>(versionsDataGrid.getItems().getItems());
        assertThat(versions).hasSizeGreaterThanOrEqualTo(2);

        versionsDataGrid.asMultiSelect().select(versions.get(0), versions.get(1));

        JmixButton compareVersionsButton = UiTestUtils.getComponent(detailView, "compareVersionsButton");
        Action compareVersionsAction = compareVersionsButton.getAction();
        assertThat(compareVersionsAction).isNotNull();
        assertThat(versionsDataGrid.getSelectedItems()).hasSize(2);
        assertThat(compareVersionsAction.isEnabled()).isTrue();
        assertThatCode(() -> compareVersionsAction.actionPerform(null)).doesNotThrowAnyException();
    }

    @AfterEach
    void tearDown() {
        for (Prompt prompt : prompts) {
            jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
            jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
        }
        prompts.clear();
    }

    private Prompt createPromptWithVersions() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode("ui-test-" + System.nanoTime());
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt = dataManager.save(prompt);
        prompts.add(prompt);

        for (int number = 1; number <= 2; number++) {
            PromptVersion version = dataManager.create(PromptVersion.class);
            version.setPrompt(prompt);
            version.setNumber(number);
            version.setText("body " + number);
            version.setStatus(PromptStatus.DRAFT);
            version.setAuthor(admin);
            dataManager.save(version);
        }
        return prompt;
    }
}
