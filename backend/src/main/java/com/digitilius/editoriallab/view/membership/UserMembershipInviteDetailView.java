// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.membership;

import com.digitilius.editoriallab.entity.UserMembershipInvite;
import com.digitilius.editoriallab.service.UserInviteService;
import com.vaadin.flow.component.textfield.PasswordField;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.view.*;
import io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent;
import io.jmix.flowui.util.OperationResult;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Objects;

@ViewController(id = "editlab_UserMembershipInvite.detail")
@ViewDescriptor(path = "user-membership-invite-detail-view.xml")
@EditedEntityContainer("inviteDc")
@DialogMode(width = "32em")
public class UserMembershipInviteDetailView extends StandardDetailView<UserMembershipInvite> {

    @ViewComponent
    private PasswordField passwordField;
    @ViewComponent
    private PasswordField confirmPasswordField;
    @ViewComponent
    private TypedTextField<String> usernameField;
    @ViewComponent
    private MessageBundle messageBundle;
    @Autowired
    private UserInviteService userInviteService;

    @Subscribe
    public void onInitEntity(final InitEntityEvent<UserMembershipInvite> event) {
        event.getEntity().setActive(true);
        usernameField.focus();
    }

    @Subscribe
    public void onValidation(final ValidationEvent event) {
        if (!Objects.equals(passwordField.getValue(), confirmPasswordField.getValue())) {
            event.getErrors().add(messageBundle.getMessage("passwordsDoNotMatch"));
        }
    }

    @Subscribe
    public void onBeforeSave(final BeforeSaveEvent event) {
        getEditedEntity().setPassword(passwordField.getValue());
        userInviteService.createUserWithMembership(getEditedEntity());
        event.preventSave(OperationResult.success());
        close(StandardOutcome.SAVE);
    }
}