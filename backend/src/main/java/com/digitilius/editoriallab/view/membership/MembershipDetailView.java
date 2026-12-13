// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.membership;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.*;

@Route(value = "memberships/:id", layout = MainView.class)
@ViewController(id = "editlab_Membership.detail")
@ViewDescriptor(path = "membership-detail-view.xml")
@EditedEntityContainer("membershipDc")
public class MembershipDetailView extends StandardDetailView<Membership> {
}