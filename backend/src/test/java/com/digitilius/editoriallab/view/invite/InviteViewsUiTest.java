// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.invite;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.service.InviteService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.Metadata;
import io.jmix.core.metamodel.model.MetaProperty;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.checkbox.JmixCheckbox;
import io.jmix.flowui.component.textfield.TypedTextField;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InviteViewsUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Autowired
    InviteService inviteService;

    @Autowired
    Metadata metadata;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<UUID> inviteIds = new ArrayList<>();

    @Test
    void inviteListViewOpens() {
        viewNavigators.view(UiTestUtils.getCurrentView(), InviteListView.class).navigate();
        assertThat((Object) UiTestUtils.getCurrentView()).isInstanceOf(InviteListView.class);
    }

    @Test
    void createInviteWithDefaultsShowsCopyableLinkAfterSave() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), Invite.class)
                .newEntity()
                .withViewClass(InviteDetailView.class)
                .navigate();

        InviteDetailView detailView = UiTestUtils.getCurrentView();
        assertThat(detailView).isNotNull();

        JmixCheckbox activeField = UiTestUtils.getComponent(detailView, "activeField");
        MetaProperty activeProperty = metadata.getClass(Invite.class).getProperty("active");
        assertThat(activeProperty.isMandatory()).isFalse();
        assertThat(activeField.isRequired()).isFalse();

        Invite entity = detailView.getEditedEntity();
        assertThat(entity.getMaxUses()).isEqualTo(1);
        assertThat(entity.getActive()).isTrue();

        detailView.save();

        entity = detailView.getEditedEntity();
        inviteIds.add(entity.getId());
        assertThat(entity.getToken()).isNotBlank();

        TypedTextField<String> inviteLinkField = UiTestUtils.getComponent(detailView, "inviteLinkField");
        String shownLink = inviteLinkField.getValue();
        assertThat(shownLink).isEqualTo(inviteService.buildInviteLink(entity.getToken()));

        JmixButton copyLinkButton = UiTestUtils.getComponent(detailView, "copyLinkButton");
        assertThat(copyLinkButton.isVisible()).isTrue();
    }

    @AfterEach
    void tearDown() {
        for (UUID id : inviteIds) {
            jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", id);
            jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", id);
        }
        inviteIds.clear();
    }
}