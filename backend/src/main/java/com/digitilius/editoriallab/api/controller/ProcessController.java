// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.ProcessApi;
import com.digitilius.editoriallab.api.generated.model.ActionButton;
import com.digitilius.editoriallab.api.generated.model.ActionPanel;
import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.Blocker;
import com.digitilius.editoriallab.api.generated.model.PanelAction;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.process.ArticleActionService;
import com.digitilius.editoriallab.security.CurrentUserService;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.web.bind.annotation.RestController;

/**
 * Action panel of an article and its actions ({@code process} tag of the contract).
 */
@RestController
public class ProcessController implements ProcessApi {

    private final CurrentUserService currentUserService;
    private final ArticleActionService articleActionService;
    private final ArticleApiMapper articleApiMapper;

    public ProcessController(CurrentUserService currentUserService,
                             ArticleActionService articleActionService,
                             ArticleApiMapper articleApiMapper) {
        this.currentUserService = currentUserService;
        this.articleActionService = articleActionService;
        this.articleApiMapper = articleApiMapper;
    }

    @Override
    public ActionPanel doAction(UUID id, PanelAction action, ActionRequest actionRequest) {
        UUID userId = currentUserService.requireUserId();
        boolean override = actionRequest != null && Boolean.TRUE.equals(actionRequest.getOverride());
        String reason = actionRequest == null ? null : actionRequest.getReason();
        String comment = actionRequest == null ? null : actionRequest.getComment();
        return toApi(articleActionService.perform(id, userId, action.getValue(), comment, reason, override));
    }

    @Override
    public ActionPanel getPanel(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return toApi(articleActionService.panel(id, userId));
    }

    private ActionPanel toApi(ArticleActionService.Panel panel) {
        ActionPanel model = new ActionPanel();
        model.setArticleId(panel.article().getId());
        model.setState(ArticleApiMapper.toApiState(panel.article().getState()));
        model.currentAction(panel.openAction() == null ? null : panel.openAction().getActionType().getId());
        model.setAssignee(articleApiMapper.toMemberRef(panel.article().getCurrentAssignee()));
        model.setButtons(new ArrayList<>(panel.buttons().stream().map(button -> {
            ActionButton api = new ActionButton();
            api.setAction(PanelAction.fromValue(button.action()));
            api.setLabel(button.label());
            api.setEnabled(button.enabled());
            api.setRequiresReason(button.requiresReason());
            api.setCanOverride(button.canOverride());
            return api;
        }).toList()));
        model.setBlockers(new ArrayList<>(panel.blockers().stream().map(ProcessController::toApiBlocker).toList()));
        return model;
    }

    private static Blocker toApiBlocker(com.digitilius.editoriallab.process.guard.Blocker blocker) {
        Blocker api = new Blocker();
        api.setKind(switch (blocker.kind()) {
            case FINDING -> Blocker.KindEnum.FINDING;
            case RUN -> Blocker.KindEnum.RUN;
            case REQUIREMENT -> Blocker.KindEnum.REQUIREMENT;
            case OTHER -> Blocker.KindEnum.OTHER;
        });
        if (blocker.id() != null) {
            api.setId(blocker.id());
        }
        api.setTitle(blocker.title());
        return api;
    }
}
