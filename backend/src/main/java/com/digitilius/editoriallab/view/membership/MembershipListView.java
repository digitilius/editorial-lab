// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.membership;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.UserMembershipInvite;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.DialogWindows;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionLoader;
import com.vaadin.flow.component.ClickEvent;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "memberships", layout = MainView.class)
@ViewController(id = "editlab_Membership.list")
@ViewDescriptor(path = "membership-list-view.xml")
@LookupComponent("membershipsDataGrid")
@DialogMode(width = "64em")
public class MembershipListView extends StandardListView<Membership> {

    @Autowired
    private DialogWindows dialogWindows;
    @ViewComponent
    private CollectionLoader<Membership> membershipsDl;

    @Subscribe("createUserMembershipButton")
    public void onCreateUserMembershipButtonClick(final ClickEvent<JmixButton> event) {
        dialogWindows.detail(this, UserMembershipInvite.class)
                .newEntity()
                .withAfterCloseListener(closeEvent -> {
                    if (closeEvent.closedWith(StandardOutcome.SAVE)) {
                        membershipsDl.load();
                    }
                })
                .open();
    }
}