// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.invite;

import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.service.InviteService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.util.RemoveOperation;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Supply;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "invites", layout = MainView.class)
@ViewController(id = "editlab_Invite.list")
@ViewDescriptor(path = "invite-list-view.xml")
@LookupComponent("invitesDataGrid")
@DialogMode(width = "72em")
public class InviteListView extends StandardListView<Invite> {

    @Autowired
    private InviteService inviteService;

    @Autowired
    private RemoveOperation removeOperation;

    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private DataGrid<Invite> invitesDataGrid;

    @Install(to = "invitesDataGrid.createAction", subject = "initializer")
    private void onCreateInitializer(Invite entity) {
        entity.setMaxUses(1);
        entity.setUsedCount(0);
        entity.setActive(true);
    }

    @Supply(to = "invitesDataGrid.shortLink", subject = "renderer")
    private Renderer<Invite> shortLinkRenderer() {
        return new TextRenderer<>(invite -> {
            String token = invite.getToken();
            if (token == null || token.isBlank()) {
                return "";
            }
            return inviteService.buildInviteLink(token);
        });
    }

    @Supply(to = "invitesDataGrid.uses", subject = "renderer")
    private Renderer<Invite> usesRenderer() {
        return new TextRenderer<>(invite -> {
            Integer used = invite.getUsedCount() != null ? invite.getUsedCount() : 0;
            Integer max = invite.getMaxUses() != null ? invite.getMaxUses() : 0;
            return used + " / " + max;
        });
    }

    @Subscribe("invitesDataGrid.removeAction")
    public void onInvitesDataGridRemoveAction(final ActionPerformedEvent event) {
        Invite selected = invitesDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        if (selected.getUsedCount() != null && selected.getUsedCount() > 0) {
            notifications.create(messageBundle.getMessage("remove.usedWarning"))
                    .withType(Notifications.Type.WARNING)
                    .show();
            return;
        }
        removeOperation.removeSelected(invitesDataGrid);
    }

    @Subscribe("invitesDataGrid.copyInviteLinkAction")
    public void onCopyInviteLinkAction(final ActionPerformedEvent event) {
        Invite selected = invitesDataGrid.getSingleSelectedItem();
        if (selected == null || selected.getToken() == null || selected.getToken().isBlank()) {
            return;
        }
        String link = inviteService.buildInviteLink(selected.getToken());
        getUI().ifPresent(ui -> ui.getPage().executeJs("navigator.clipboard.writeText($0)", link));
        notifications.create(messageBundle.getMessage("linkCopied"))
                .withType(Notifications.Type.SUCCESS)
                .show();
    }

    @Install(to = "invitesDataGrid.copyInviteLinkAction", subject = "enabledRule")
    private boolean copyInviteLinkActionEnabled() {
        Invite selected = invitesDataGrid.getSingleSelectedItem();
        return selected != null && selected.getToken() != null && !selected.getToken().isBlank();
    }
}