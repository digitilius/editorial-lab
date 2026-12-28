// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.invite;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.InviteRedemption;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.InviteService;
import com.digitilius.editoriallab.view.editorialoffice.EditorialOfficeDetailView;
import com.digitilius.editoriallab.view.main.MainView;
import com.digitilius.editoriallab.view.user.UserDetailView;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.router.Route;
import io.jmix.core.EntityStates;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Supply;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "invites/:id", layout = MainView.class)
@ViewController(id = "editlab_Invite.detail")
@ViewDescriptor(path = "invite-detail-view.xml")
@EditedEntityContainer("inviteDc")
public class InviteDetailView extends StandardDetailView<Invite> {

    @Autowired
    private InviteService inviteService;

    @Autowired
    private EntityStates entityStates;

    @Autowired
    private Notifications notifications;

    @Autowired
    private ViewNavigators viewNavigators;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private TypedTextField<String> tokenField;

    @ViewComponent
    private TypedTextField<String> inviteLinkField;

    @ViewComponent
    private JmixButton copyLinkButton;

    @ViewComponent
    private CollectionLoader<InviteRedemption> redemptionsDl;

    @Subscribe
    public void onInitEntity(final InitEntityEvent<Invite> event) {
        Invite invite = event.getEntity();
        if (invite.getMaxUses() == null) {
            invite.setMaxUses(1);
        }
        if (invite.getUsedCount() == null) {
            invite.setUsedCount(0);
        }
        invite.setActive(true);
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        refreshLinkFields();
        if (!entityStates.isNew(getEditedEntity()) && getEditedEntity().getId() != null) {
            redemptionsDl.setParameter("inviteId", getEditedEntity().getId());
            redemptionsDl.load();
        }
    }

    @Subscribe
    public void onAfterSave(final AfterSaveEvent event) {
        refreshLinkFields();
    }

    @Subscribe("copyLinkButton")
    public void onCopyLinkButtonClick(final com.vaadin.flow.component.ClickEvent<JmixButton> event) {
        String link = inviteLinkField.getValue();
        if (link == null || link.isBlank()) {
            return;
        }
        getUI().ifPresent(ui -> ui.getPage().executeJs("navigator.clipboard.writeText($0)", link));
        notifications.create(messageBundle.getMessage("linkCopied"))
                .withType(Notifications.Type.SUCCESS)
                .show();
    }

    @Supply(to = "redemptionsDataGrid.user", subject = "renderer")
    private Renderer<InviteRedemption> redemptionUserRenderer() {
        return new ComponentRenderer<>(redemption -> {
            User user = redemption.getUser();
            if (user == null || user.getId() == null) {
                return new Span("");
            }
            JmixButton link = new JmixButton();
            link.setText(user.getDisplayName());
            link.addThemeNames("tertiary", "tertiary-inline");
            link.addClickListener(e -> viewNavigators.detailView(this, User.class)
                    .editEntity(user)
                    .withViewClass(UserDetailView.class)
                    .navigate());
            return link;
        });
    }

    @Supply(to = "redemptionsDataGrid.office", subject = "renderer")
    private Renderer<InviteRedemption> redemptionOfficeRenderer() {
        return new ComponentRenderer<>(redemption -> {
            EditorialOffice office = redemption.getOffice();
            if (office == null || office.getId() == null) {
                return new Span("");
            }
            String label = office.getName() != null ? office.getName() : office.getSlug();
            JmixButton link = new JmixButton();
            link.setText(label);
            link.addThemeNames("tertiary", "tertiary-inline");
            link.addClickListener(e -> viewNavigators.detailView(this, EditorialOffice.class)
                    .editEntity(office)
                    .withViewClass(EditorialOfficeDetailView.class)
                    .navigate());
            return link;
        });
    }

    private void refreshLinkFields() {
        Invite invite = getEditedEntity();
        String token = invite.getToken();
        if (token == null || token.isBlank()) {
            tokenField.clear();
            inviteLinkField.clear();
            copyLinkButton.setVisible(false);
            return;
        }
        tokenField.setValue(token);
        inviteLinkField.setValue(inviteService.buildInviteLink(token));
        copyLinkButton.setVisible(true);
    }
}