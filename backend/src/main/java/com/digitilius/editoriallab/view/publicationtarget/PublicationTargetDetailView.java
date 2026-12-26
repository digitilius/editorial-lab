// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.publicationtarget;

import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.publication.PublicationTargetService;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterRegistry;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.Route;
import io.jmix.core.EntityStates;
import io.jmix.flowui.component.combobox.JmixComboBox;
import io.jmix.flowui.component.textfield.JmixPasswordField;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "publication-targets/:id", layout = MainView.class)
@ViewController(id = "editlab_PublicationTarget.detail")
@ViewDescriptor(path = "publication-target-detail-view.xml")
@EditedEntityContainer("publicationTargetDc")
public class PublicationTargetDetailView extends StandardDetailView<PublicationTarget> {

    @Autowired
    private PublicationTargetService publicationTargetService;

    @Autowired
    private PublicationAdapterRegistry adapterRegistry;

    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private JmixComboBox<String> adapterTypeField;

    @ViewComponent
    private TypedTextField<String> credentialsUsernameField;

    @ViewComponent
    private JmixPasswordField applicationPasswordField;

    @ViewComponent
    private Span credentialsHint;

    @Subscribe
    public void onInit(final InitEvent event) {
        adapterTypeField.setItems(adapterRegistry.registeredAdapterTypes());
    }

    @Subscribe
    public void onInitEntity(final InitEntityEvent<PublicationTarget> event) {
        event.getEntity().setActive(true);
        if (!adapterRegistry.registeredAdapterTypes().isEmpty()) {
            event.getEntity().setAdapterType(adapterRegistry.registeredAdapterTypes().getFirst());
        }
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        PublicationTarget entity = getEditedEntity();
        credentialsHint.setVisible(publicationTargetService.hasStoredCredentials(entity));
        if (!entityStates.isNew(entity)) {
            String username = publicationTargetService.decryptUsername(entity);
            if (username != null) {
                credentialsUsernameField.setValue(username);
            }
        }
        applicationPasswordField.clear();
    }

    @Subscribe
    public void onBeforeSave(final BeforeSaveEvent event) {
        PublicationTarget entity = getEditedEntity();
        publicationTargetService.mergeCredentialsFromUi(
                entity,
                credentialsUsernameField.getValue(),
                applicationPasswordField.getValue(),
                entityStates.isNew(entity));
    }
}