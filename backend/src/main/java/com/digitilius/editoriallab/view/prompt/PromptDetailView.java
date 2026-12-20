// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.prompt;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.service.PromptVersionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.core.EntityStates;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

@Route(value = "prompts/:id", layout = MainView.class)
@ViewController(id = "editlab_Prompt.detail")
@ViewDescriptor(path = "prompt-detail-view.xml")
@EditedEntityContainer("promptDc")
public class PromptDetailView extends StandardDetailView<Prompt> {

    @Autowired
    private PromptVersionService promptVersionService;
    @Autowired
    private ViewNavigators viewNavigators;
    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private CollectionLoader<PromptVersion> versionsDl;

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        if (!entityStates.isNew(getEditedEntity())) {
            getViewData().loadAll();
        }
    }

    @Subscribe("createDraftAction")
    public void onCreateDraftAction(final ActionPerformedEvent event) {
        UUID promptId = getEditedEntity().getId();
        if (promptId == null) {
            return;
        }
        PromptVersion draft = promptVersionService.createDraft(promptId, null);
        versionsDl.load();
        viewNavigators.detailView(this, PromptVersion.class)
                .editEntity(draft)
                .withBackwardNavigation(true)
                .navigate();
    }

    @Install(to = "createDraftAction", subject = "enabledRule")
    private boolean createDraftActionEnabledRule() {
        return !entityStates.isNew(getEditedEntity()) && getEditedEntity().getId() != null;
    }
}